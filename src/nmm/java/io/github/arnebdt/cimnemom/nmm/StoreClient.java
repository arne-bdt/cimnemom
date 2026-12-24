package io.github.arnebdt.cimnemom.nmm;

import io.github.arnebdt.cimnemom.data.Blobs;
import eu.neverblink.jelly.convert.jena.riot.JellyLanguage;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.GraphState;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.web.VersionHeaders;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.sparql.core.DatasetGraphFactory;
import org.apache.jena.sparql.core.Quad;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

/** Sends requests to the store. It uses only the public interface of the store. */
// [impl->dsn~store-client~1]
@Component
class StoreClient {

    /** The store does not return more commits. */
    private static final int MAX_HISTORY = 1000;
    private static final JsonMapper JSON = JsonMapper.shared();

    /** The answer of the store. The caller must close it. */
    record Answer(int status, HttpHeaders headers, InputStream body, AutoCloseable response) implements AutoCloseable {

        String header(String name) {
            return headers.getFirst(name);
        }

        UUID commit() {
            return UUID.fromString(headers.getFirst(HttpHeaders.ETAG).replace("\"", ""));
        }

        <T> T json(Class<T> type) {
            return JSON.readValue(body, type);
        }

        @Override
        public void close() {
            try {
                response.close();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
    }

    /** The store did not do a request. Its message is also correct for the client of this service. */
    static final class StoreException extends RuntimeException {
        private final int status;
        private final transient MediaType type;
        private final byte[] body;

        StoreException(int status, MediaType type, byte[] body) {
            super("The store returned the status " + status + ": " + new String(body, StandardCharsets.UTF_8));
            this.status = status;
            this.type = type;
            this.body = body;
        }

        static StoreException busy() {
            return new StoreException(503, MediaType.APPLICATION_PROBLEM_JSON, ("{\"title\":\"Service Unavailable\",\"status\":503,\"code\":\"busy\","
                    + "\"detail\":\"Too many clients change the dataset. The change has no effect. Try again.\"}").getBytes(StandardCharsets.UTF_8));
        }

        int status() {
            return status;
        }

        MediaType type() {
            return type;
        }

        byte[] body() {
            return body;
        }

        /** A different client changed the branch. */
        boolean isOutdated() {
            return status == HttpStatus.PRECONDITION_FAILED.value();
        }
    }

    private record GraphSize(String name, long size) {
    }

    private record Ref(String type, String name, UUID commit) {
    }

    private final URI address;
    private final RestClient client;

    StoreClient(NmmSettings settings, RestClient.Builder builder) {
        address = settings.storeUrl();
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                .proxy(HttpClient.Builder.NO_PROXY).executor(Executors.newVirtualThreadPerTaskExecutor()).build());
        factory.setReadTimeout(settings.storeTimeout());
        client = builder.requestFactory(factory).build();
    }

    /** One part of a path or one value of a parameter. */
    static String encode(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8).replace("+", "%20");
    }

    static String path(String dataset, String rest) {
        return "/" + encode(dataset) + rest;
    }

    /**
     * Send a request.
     *
     * @param path the encoded path and the encoded parameters
     * @throws StoreException if the store returns an error
     */
    Answer send(HttpMethod method, String path, HttpHeaders headers, byte[] body) {
        var request = client.method(method).uri(URI.create(address.toString().replaceFirst("/$", "") + path))
                .headers(all -> all.addAll(headers));
        if (body != null) {
            request.body(body);
        }
        return request.exchange((sent, response) -> {
            if (response.getStatusCode().isError()) {
                try (response) {
                    throw new StoreException(response.getStatusCode().value(), response.getHeaders().getContentType(),
                            response.getBody().readAllBytes());
                }
            }
            return new Answer(response.getStatusCode().value(), response.getHeaders(), response.getBody(), response::close);
        }, false);
    }

    private <T> T get(String path, Class<T> type) {
        try (var answer = send(HttpMethod.GET, path, new HttpHeaders(), null)) {
            return answer.json(type);
        }
    }

    UUID head(String dataset, String branch) {
        return get(path(dataset, "/version/branches/" + encode(branch)), Ref.class).commit();
    }

    Commit commit(String dataset, UUID id) {
        return get(path(dataset, "/version/commits/" + id), Commit.class);
    }

    /** Find the commit that a selector points to. */
    UUID resolve(String dataset, Selector selector) {
        if (selector.commit() != null) {
            return selector.commit();
        }
        var parameters = selector.tag() != null ? "tag=" + encode(selector.tag()) : "branch=" + encode(selector.branch());
        if (selector.asOf() != null) {
            parameters += "&asOf=" + encode(selector.asOf().toString());
        }
        return get(path(dataset, "/version/history?limit=1&" + parameters), Commit[].class)[0].id();
    }

    /** The newest commit, up to a commit, that changed one of the graphs. */
    UUID lastChange(String dataset, UUID commit, List<Node> graphs) {
        return get(path(dataset, "/version/history?limit=1&commit=" + commit + graphParameters(graphs)), Commit[].class)[0].id();
    }

    /** The commits, up to a commit, that changed a graph. */
    Set<UUID> changes(String dataset, UUID commit, Node graph) {
        return Stream.of(get(path(dataset, "/version/history?limit=" + MAX_HISTORY + "&commit=" + commit + graphParameters(List.of(graph))), Commit[].class))
                .map(Commit::id).collect(Collectors.toSet());
    }

    /** The names and the sizes of all graphs of a commit. */
    Map<Node, Long> graphs(String dataset, UUID commit) {
        var graphs = new LinkedHashMap<Node, Long>();
        for (var graph : get(path(dataset, "/version/commits/" + commit + "/graphs"), GraphSize[].class)) {
            graphs.put(graph.name().equals("default") ? Quad.defaultGraphIRI : NodeFactory.createURI(graph.name()), graph.size());
        }
        return graphs;
    }

    Graph graph(String dataset, UUID commit, Node name) {
        var headers = new HttpHeaders();
        headers.set(HttpHeaders.ACCEPT, JellyLanguage.JELLY.getHeaderString());
        var parameter = Quad.isDefaultGraph(name) ? "default" : "graph=" + encode(name.getURI());
        try (var answer = send(HttpMethod.GET, path(dataset, "/data?commit=" + commit + "&" + parameter), headers, null)) {
            var graph = GraphState.newGraph();
            RDFParser.source(answer.body()).forceLang(JellyLanguage.JELLY).parse(graph);
            return graph;
        }
    }

    /** The graph, or an empty graph if the commit or the graph does not exist. */
    Graph graphOrEmpty(String dataset, UUID commit, Node name) {
        try {
            return graph(dataset, commit, name);
        } catch (StoreException e) {
            if (e.status() == HttpStatus.NOT_FOUND.value()) {
                return GraphMemFactory.empty();
            }
            throw e;
        }
    }

    /** All graphs of a commit whose names have one of the starts. */
    Map<Node, Graph> graphsWith(String dataset, UUID commit, List<String> starts) {
        var names = graphs(dataset, commit).keySet().stream().map(Node::toString).filter(name -> starts.stream().anyMatch(name::startsWith)).toList();
        if (names.isEmpty()) {
            return Map.of();
        }
        // A filter for the names would read all data of the dataset.
        var query = names.stream().map(name -> "<" + name + ">").collect(Collectors.joining(" ",
                "CONSTRUCT { GRAPH ?g { ?s ?p ?o } } WHERE { VALUES ?g { ", " } GRAPH ?g { ?s ?p ?o } }"));
        var headers = new HttpHeaders();
        headers.set(HttpHeaders.ACCEPT, Lang.NQUADS.getHeaderString());
        headers.set(HttpHeaders.CONTENT_TYPE, "application/sparql-query");
        try (var answer = send(HttpMethod.POST, path(dataset, "/sparql?commit=" + commit), headers, query.getBytes(StandardCharsets.UTF_8))) {
            var graphs = new LinkedHashMap<Node, Graph>();
            var data = DatasetGraphFactory.create();
            RDFParser.source(answer.body()).forceLang(Lang.NQUADS).parse(data);
            data.listGraphNodes().forEachRemaining(name -> graphs.put(name, data.getGraph(name)));
            return graphs;
        }
    }

    /**
     * Make a commit.
     *
     * @param expected   the commit that the changes apply to. If it is not the newest commit, the store rejects the request.
     * @param parameters more parameters, for example "&merged=ID", or an empty text
     */
    Answer commit(String dataset, String branch, UUID expected, Commit.Info info, Changes changes, String parameters) {
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(VersionHeaders.CHANGES));
        headers.setIfMatch("\"" + expected + "\"");
        headers.set(VersionHeaders.AUTHOR, VersionHeaders.encode(info.author()));
        headers.set(VersionHeaders.MESSAGE, VersionHeaders.encode(info.message()));
        var patch = new ByteArrayOutputStream();
        Blobs.writeChanges(changes, patch);
        return send(HttpMethod.POST, path(dataset, "/version/commits?branch=" + encode(branch) + parameters), headers, patch.toByteArray());
    }

    static String graphParameters(List<Node> graphs) {
        var parameters = new StringBuilder();
        graphs.forEach(graph -> parameters.append("&graph=").append(encode(graph.toString())));
        return parameters.toString();
    }

    static Changes changes(Answer answer) {
        try (var in = answer.body()) {
            return Blobs.readChanges(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
