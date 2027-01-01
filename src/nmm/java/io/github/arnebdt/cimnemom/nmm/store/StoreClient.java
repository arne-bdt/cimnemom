package io.github.arnebdt.cimnemom.nmm.store;

import com.fasterxml.jackson.annotation.JsonInclude;
import eu.neverblink.jelly.convert.jena.riot.JellyLanguage;
import eu.neverblink.jelly.convert.jena.sparql.JellySparqlLanguage;
import io.github.arnebdt.cimnemom.data.Blobs;
import io.github.arnebdt.cimnemom.data.GraphCopies;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.text.PatchTexts;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.GraphState;
import io.github.arnebdt.cimnemom.version.Operation;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.web.Access;
import io.github.arnebdt.cimnemom.web.ServiceClient;
import io.github.arnebdt.cimnemom.web.ServiceKey;
import io.github.arnebdt.cimnemom.web.VersionHeaders;
import io.github.arnebdt.cimnemom.web.ViewHeader;
import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PushbackInputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.riot.ResultSetMgr;
import org.apache.jena.sparql.core.DatasetGraphFactory;
import org.apache.jena.sparql.core.Quad;
import org.apache.jena.sparql.engine.binding.Binding;
import org.apache.jena.sparql.exec.RowSet;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.FastByteArrayOutputStream;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

/** Sends requests to the store. It uses only the public interface of the store. */
// [impl->dsn~store-client~3]
@Component
public class StoreClient {

    private static final JsonMapper JSON = JsonMapper.shared();

    /** The answer of the store. The caller must close it. */
    public record Answer(int status, HttpHeaders headers, InputStream body, AutoCloseable response) implements AutoCloseable {

        public String header(String name) {
            return headers.getFirst(name);
        }

        public UUID commit() {
            return UUID.fromString(headers.getFirst(HttpHeaders.ETAG).replace("\"", ""));
        }

        public <T> T json(Class<T> type) {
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

    /**
     * The body of an answer. The store breaks the connection if it cannot complete its answer. Spring reads an unexpected end in the causes of an error as the end of its own client, and
     * then ends the answer normally. The client would not see that data is missing. Thus this error is not a cause.
     */
    // [impl->dsn~error-responses~1]
    private static final class Body extends FilterInputStream {
        Body(InputStream in) {
            super(in);
        }

        private static IOException incomplete(IOException e) {
            var error = new IOException("The store did not send its complete answer.");
            error.addSuppressed(e);
            return error;
        }

        @Override
        public int read() throws IOException {
            try {
                return in.read();
            } catch (IOException e) {
                throw incomplete(e);
            }
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            try {
                return in.read(buffer, offset, length);
            } catch (IOException e) {
                throw incomplete(e);
            }
        }
    }

    /** The store did not do a request. Its message is also correct for the client of this service. */
    public static final class StoreException extends RuntimeException {
        private final int status;
        private final transient MediaType type;
        private final byte[] body;

        public StoreException(int status, MediaType type, byte[] body) {
            super("The store returned the status " + status + ": " + new String(body, StandardCharsets.UTF_8));
            this.status = status;
            this.type = type;
            this.body = body;
        }

        public static StoreException busy() {
            return busy("Too many clients change the dataset. The change has no effect. Try again.");
        }

        public static StoreException busy(String detail) {
            return new StoreException(503, MediaType.APPLICATION_PROBLEM_JSON, JSON.writeValueAsBytes(new Problem("Service Unavailable", 503, "busy", detail)));
        }

        private record Problem(String title, int status, String code, String detail) {
        }

        /** The store refused the request, thus nothing changed. After other errors, nobody knows this. */
        public boolean isRejection() {
            return status < 500 || status == HttpStatus.SERVICE_UNAVAILABLE.value() || status == HttpStatus.INSUFFICIENT_STORAGE.value();
        }

        public int status() {
            return status;
        }

        /** The description of the error for a person. The web server itself can send a page in HTML, which helps nobody. */
        public String detail() {
            var other = "The store returned the status " + status + ".";
            try {
                return JSON.readTree(body).path("detail").asString(other);
            } catch (tools.jackson.core.JacksonException e) {
                return other;
            }
        }

        public MediaType type() {
            return type;
        }

        public byte[] body() {
            return body;
        }

        /** A different client changed the branch. */
        public boolean isOutdated() {
            return status == HttpStatus.PRECONDITION_FAILED.value();
        }
    }

    private record Contains(boolean contains) {
    }

    private record GraphSize(String name, long size) {
    }

    /** A branch or a tag. */
    public record Ref(String type, String name, UUID commit, @JsonInclude(JsonInclude.Include.NON_NULL) Boolean loaded) {
    }

    /** The number of commits in one answer. A longer history needs more requests. */
    private static final int COMMITS = 100;

    private final URI address;
    private final RestClient client;
    /** The key for the store, or null. */
    private final String key;

    public StoreClient(NmmSettings settings, RestClient.Builder builder) {
        address = settings.storeUrl();
        key = ServiceKey.of(settings.storeSecret());
        var factory = new JdkClientHttpRequestFactory(new ServiceClient(HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY)));
        factory.setReadTimeout(settings.storeTimeout());
        client = builder.requestFactory(factory).build();
    }

    /** One part of a path or one value of a parameter. */
    public static String encode(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8).replace("+", "%20");
    }

    public static String path(String dataset, String rest) {
        return "/" + encode(dataset) + rest;
    }

    /**
     * Send a request.
     *
     * @param path the encoded path and the encoded parameters
     * @throws StoreException if the store returns an error
     */
    public Answer send(HttpMethod method, String path, HttpHeaders headers, byte[] body) {
        var request = request(method, path, headers);
        if (body != null) {
            request.body(body);
        }
        return exchange(request);
    }

    /** Send a request, and do not keep its body in memory. */
    // [impl->dsn~request-limits~4]
    public Answer stream(HttpMethod method, String path, HttpHeaders headers, InputStream body) {
        var problem = new AtomicReference<VersionException>();
        try {
            var content = new PushbackInputStream(body);
            int first = content.read();
            if (first < 0) {
                // The HTTP client of Java can fail if the stream of a body ends before the client waits for it.
                return send(method, path, headers, null);
            }
            content.unread(first);
            return exchange(request(method, path, headers).body(out -> {
                try {
                    content.transferTo(out);
                } catch (VersionException e) {
                    // The body is larger than the limit. The store must not get the end of the request.
                    problem.set(e);
                    throw new IOException(e);
                }
            }));
        } catch (RuntimeException e) {
            throw problem.get() == null ? e : problem.get();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private RestClient.RequestBodySpec request(HttpMethod method, String path, HttpHeaders headers) {
        return client.method(method).uri(URI.create(address.toString().replaceFirst("/$", "") + path)).headers(all -> {
            all.addAll(headers);
            if (key != null) {
                all.setBearerAuth(key);
            }
        });
    }

    private static Answer exchange(RestClient.RequestBodySpec request) {
        return request.exchange((sent, response) -> {
            if (response.getStatusCode().value() == HttpStatus.UNAUTHORIZED.value()) {
                // The login of the user is correct. Thus the client must not get this status.
                try (response) {
                    throw new StoreException(HttpStatus.BAD_GATEWAY.value(), MediaType.APPLICATION_PROBLEM_JSON, ("{\"title\":\"Bad Gateway\",\"status\":502,\"code\":\"store\","
                            + "\"detail\":\"The store rejects the key of this service. The operator must give the same secret to the two services.\"}").getBytes(StandardCharsets.UTF_8));
                }
            }
            if (response.getStatusCode().isError()) {
                try (response) {
                    throw new StoreException(response.getStatusCode().value(), response.getHeaders().getContentType(),
                            response.getBody().readAllBytes());
                }
            }
            return new Answer(response.getStatusCode().value(), response.getHeaders(), new Body(response.getBody()), response::close);
        }, false);
    }

    /** Send the permissions of a user to the store. Without them, the store does the request without a limit. */
    // [impl->dsn~permission-enforcement~1]
    public static void limit(HttpHeaders headers, Access access) {
        if (!access.isAll()) {
            headers.set(Access.HEADER, access.encode());
        }
    }

    private <T> T get(String path, Class<T> type) {
        try (var answer = send(HttpMethod.GET, path, new HttpHeaders(), null)) {
            return answer.json(type);
        }
    }

    public UUID head(String dataset, String branch) {
        return get(path(dataset, "/version/branches/" + encode(branch)), Ref.class).commit();
    }

    /** All branches with their newest commits. This is not a use of a temporary branch. */
    public Map<String, Ref> branches(String dataset) {
        return Stream.of(get(path(dataset, "/version/refs"), Ref[].class)).filter(ref -> ref.type().equals("branch"))
                .collect(Collectors.toMap(Ref::name, ref -> ref));
    }

    public Commit commit(String dataset, UUID id) {
        return get(path(dataset, "/version/commits/" + id), Commit.class);
    }

    public boolean exists(String dataset, UUID id) {
        return contains(dataset, id, id);
    }

    /** Make a commit of a temporary branch permanent, also if the branch disappears. */
    // [impl->dsn~kept-commits~1]
    public void keep(String dataset, UUID id) {
        send(HttpMethod.POST, path(dataset, "/version/commits/" + id + "/keep"), new HttpHeaders(), new byte[0]).close();
    }

    private record Origin(String branch) {
    }

    /** The branch for which somebody made a commit. The result is empty if this branch does not exist now. */
    // [impl->dsn~commit-origin~1]
    public Optional<String> origin(String dataset, UUID id) {
        return Optional.ofNullable(get(path(dataset, "/version/commits/" + id + "/origin"), Origin.class).branch());
    }

    /** Tells if the database of the store contains a commit. */
    public enum SavingState { SAVED, SAVING, FAILED }

    /** @param problem the reason why the last attempt failed, or null */
    public record Saving(UUID commit, SavingState state, @JsonInclude(JsonInclude.Include.NON_NULL) String problem) {
    }

    /**
     * Ask if a commit is saved.
     *
     * @param wait the number of seconds until the answer, if there is no result before. The maximum is 60.
     */
    // [impl->dsn~import-saving~3]
    public Saving saving(String dataset, UUID id, int wait) {
        return get(path(dataset, "/version/commits/" + id + "/saving?wait=" + wait), Saving.class);
    }

    /** Find the commit that a selector points to. */
    public UUID resolve(String dataset, Selector selector) {
        if (selector.commit() != null) {
            return selector.commit();
        }
        var parameters = selector.tag() != null ? "tag=" + encode(selector.tag()) : "branch=" + encode(selector.branch());
        if (selector.asOf() != null) {
            parameters += "&asOf=" + encode(selector.asOf().toString());
        }
        return get(path(dataset, "/version/history?limit=1&" + parameters), Commit[].class)[0].id();
    }

    /** Find a commit in the same way as the store: the name of a branch or a tag, or an identifier. */
    public UUID find(String dataset, String name) {
        if (name == null) {
            return head(dataset, Selector.MAIN);
        }
        if (Selector.isId(name)) {
            return UUID.fromString(name);
        }
        for (var ref : get(path(dataset, "/version/refs"), Ref[].class)) {
            if (ref.name().equals(name)) {
                return ref.commit();
            }
        }
        // The list does not contain temporary branches.
        if (new Selector(name, null, null, null).isTemporary()) {
            return head(dataset, name);
        }
        try {
            return UUID.fromString(name);
        } catch (IllegalArgumentException e) {
            throw new VersionException(VersionException.Code.NOT_FOUND, "There is no branch, no tag and no commit " + name);
        }
    }

    /** The commits of an author that one version contains and a different version does not contain. */
    public List<Commit> commitsSince(String dataset, UUID commit, UUID since, String author) {
        return List.of(get(path(dataset, "/version/commits?commit=" + commit + "&since=" + since + "&author=" + encode(author)), Commit[].class));
    }

    /**
     * The changes of a version since its newest common commit with a different version.
     *
     * @param base the common commit
     */
    public record Since(UUID version, UUID base, Changes changes) {
    }

    public Since changesSince(String dataset, UUID version, UUID other) {
        try (var answer = send(HttpMethod.GET, path(dataset, "/version/changes?commit=" + version + "&since=" + other), new HttpHeaders(), null)) {
            return new Since(version, UUID.fromString(answer.header(VersionHeaders.BASES)), PatchTexts.read(answer.body()));
        }
    }

    /** The result of a CONSTRUCT query. Its blank nodes have the same names as in the graphs of the commit. */
    public Graph construct(String dataset, UUID commit, String query) {
        return construct(dataset, commit, null, query);
    }

    /** @param view the names of the graphs in the query as a {@link ViewHeader}, or null */
    public Graph construct(String dataset, UUID commit, String view, String query) {
        try (var answer = query(dataset, commit, headers(view), JellyLanguage.JELLY, query)) {
            return graph(answer.body());
        }
    }

    /**
     * The rows of a SELECT query.
     *
     * @param action gets each row. A blank node in it has a different name than in the graphs of the commit.
     */
    public void select(String dataset, UUID commit, String query, Consumer<Binding> action) {
        select(dataset, commit, null, query, action);
    }

    /** @param view the names of the graphs in the query as a {@link ViewHeader}, or null */
    public void select(String dataset, UUID commit, String view, String query, Consumer<Binding> action) {
        try (var answer = query(dataset, commit, headers(view), JellySparqlLanguage.JELLY_SPARQL, query)) {
            RowSet.adapt(ResultSetMgr.read(answer.body(), JellySparqlLanguage.JELLY_SPARQL)).forEachRemaining(action);
        }
    }

    private static HttpHeaders headers(String view) {
        var headers = new HttpHeaders();
        if (view != null) {
            headers.set(ViewHeader.NAME, view);
        }
        return headers;
    }

    private Answer query(String dataset, UUID commit, HttpHeaders headers, Lang format, String query) {
        headers.set(HttpHeaders.ACCEPT, format.getHeaderString());
        headers.set(HttpHeaders.CONTENT_TYPE, "application/sparql-query");
        return send(HttpMethod.POST, path(dataset, "/sparql?commit=" + commit), headers, query.getBytes(StandardCharsets.UTF_8));
    }

    /** The newest commit, up to a commit, that changed a graph. The result is empty if the graph never existed. */
    public Optional<UUID> lastChange(String dataset, UUID commit, Node graph) {
        var name = Quad.isDefaultGraph(graph) ? NodeFactory.createURI(Commit.DEFAULT_GRAPH) : graph;
        return Stream.of(get(path(dataset, "/version/history?limit=1&commit=" + commit + graphParameters(List.of(name))), Commit[].class)).findFirst().map(Commit::id);
    }

    /** The newest commit, up to a commit, that changed one of the graphs. */
    public UUID lastChange(String dataset, UUID commit, List<Node> graphs) {
        return get(path(dataset, "/version/history?limit=1&commit=" + commit + graphParameters(graphs)), Commit[].class)[0].id();
    }

    /**
     * The commits that changed a graph, from new to old. If a commit has more than one parent, the list continues with the first one.
     *
     * @param since the list contains all newer commits, and possibly some older ones
     */
    public List<Commit> changesOf(String dataset, UUID commit, Node graph, UUID since) {
        var result = new ArrayList<Commit>();
        for (var next = commit; next != null; ) {
            var page = get(path(dataset, "/version/history?limit=" + COMMITS + "&commit=" + next + graphParameters(List.of(graph))), Commit[].class);
            result.addAll(List.of(page));
            // The identifiers of the commits contain their time.
            next = page.length < COMMITS || page[page.length - 1].id().toString().compareTo(since.toString()) <= 0 ? null
                    : page[page.length - 1].parents().stream().findFirst().orElse(null);
        }
        return result;
    }

    /** Test if a commit is in the history of a different commit. */
    public boolean contains(String dataset, UUID commit, UUID older) {
        try {
            return get(path(dataset, "/version/contains?commit=" + commit + "&id=" + older), Contains.class).contains();
        } catch (StoreException e) {
            if (e.status() == HttpStatus.NOT_FOUND.value()) {
                // For example, a link in a study can refer to a commit of the source.
                return false;
            }
            throw e;
        }
    }

    /** The names and the sizes of all graphs of a commit. */
    public Map<Node, Long> graphs(String dataset, UUID commit) {
        var graphs = new LinkedHashMap<Node, Long>();
        for (var graph : get(path(dataset, "/version/commits/" + commit + "/graphs"), GraphSize[].class)) {
            graphs.put(graph.name().equals("default") ? Quad.defaultGraphIRI : NodeFactory.createURI(graph.name()), graph.size());
        }
        return graphs;
    }

    public Graph graph(String dataset, UUID commit, Node name) {
        try (var answer = sendForGraph(dataset, commit, name)) {
            return graph(answer.body());
        }
    }

    private Answer sendForGraph(String dataset, UUID commit, Node name) {
        var headers = new HttpHeaders();
        headers.set(HttpHeaders.ACCEPT, JellyLanguage.JELLY.getHeaderString());
        var parameter = Quad.isDefaultGraph(name) ? "default" : "graph=" + encode(name.getURI());
        return send(HttpMethod.GET, path(dataset, "/data?commit=" + commit + "&" + parameter), headers, null);
    }

    private static Graph graph(InputStream jelly) {
        var graph = GraphState.newGraph();
        RDFParser.source(jelly).forceLang(JellyLanguage.JELLY).parse(graph);
        return graph;
    }

    /**
     * Read a graph in two steps. This method waits for all data of the store. The result then makes the graph, which only needs the processor. The graph
     * is empty if the commit or the graph does not exist.
     */
    // [impl->dsn~parallel-export~1]
    public Supplier<Graph> fetch(String dataset, UUID commit, Node name) {
        var jelly = new FastByteArrayOutputStream();
        try (var answer = sendForGraph(dataset, commit, name)) {
            answer.body().transferTo(jelly);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (StoreException e) {
            if (e.status() == HttpStatus.NOT_FOUND.value()) {
                return GraphMemFactory::empty;
            }
            throw e;
        }
        return () -> graph(jelly.getInputStream());
    }

    /** The graph, or an empty graph if the commit or the graph does not exist. */
    public Graph graphOrEmpty(String dataset, UUID commit, Node name) {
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
    public Map<Node, Graph> graphsWith(String dataset, UUID commit, List<String> starts) {
        var headers = new HttpHeaders();
        headers.set(HttpHeaders.ACCEPT, JellyLanguage.JELLY.getHeaderString());
        var prefixes = starts.stream().map(start -> "&prefix=" + encode(start)).collect(Collectors.joining());
        try (var answer = send(HttpMethod.GET, path(dataset, "/data?commit=" + commit + prefixes), headers, null)) {
            var graphs = new LinkedHashMap<Node, Graph>();
            var data = DatasetGraphFactory.create();
            RDFParser.source(answer.body()).forceLang(JellyLanguage.JELLY).parse(data);
            data.listGraphNodes().forEachRemaining(name -> graphs.put(name, data.getGraph(name)));
            return graphs;
        }
    }

    /**
     * Make a commit.
     *
     * @param expected the commit that the changes apply to. If it is not the newest commit, the store rejects the request.
     * @param access   the permissions of the user
     */
    public Answer commit(String dataset, String branch, UUID expected, Commit.Info info, Changes changes, CommitOptions options, Access access) {
        var headers = headers(VersionHeaders.CHANGES, expected, info);
        limit(headers, access);
        name(headers, options.operation());
        if (changes.hasReferences()) {
            headers.set(VersionHeaders.REFERENCES, "true");
        }
        // One array for the complete request would limit its size to 2 GB.
        // [impl->dsn~changes-transfer~3]
        return exchange(request(HttpMethod.POST, path(dataset, "/version/commits?branch=" + encode(branch) + options.parameters()), headers)
                .body(out -> Blobs.writeChanges(changes, out)));
    }

    private static HttpHeaders headers(String type, UUID expected, Commit.Info info) {
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(type));
        headers.setIfMatch("\"" + expected + "\"");
        headers.set(VersionHeaders.AUTHOR, VersionHeaders.encode(info.author()));
        headers.set(VersionHeaders.MESSAGE, VersionHeaders.encode(info.message()));
        return headers;
    }

    /** Make a commit with graphs of a different dataset. The store does not send the graphs, and does not write them again. */
    public void copy(String dataset, String branch, UUID expected, UUID id, Commit.Info info, GraphCopies copies, Operation operation) {
        var body = new ByteArrayOutputStream();
        copies.write(body);
        var headers = headers(VersionHeaders.COPIES, expected, info);
        name(headers, operation);
        send(HttpMethod.POST, path(dataset, "/version/copies?branch=" + encode(branch) + "&id=" + id), headers, body.toByteArray()).close();
    }

    /** Give a change a name. The store saves only one change with this name. */
    // [impl->dsn~named-operations~1]
    public static void name(HttpHeaders headers, Operation operation) {
        if (operation != null) {
            headers.set(VersionHeaders.OPERATION, operation.header());
        }
    }

    private record Attempt(int attempt) {
    }

    private record Saved(UUID commit) {
    }

    private record Known(boolean madeDataset) {
    }

    /** Test if nobody saved data in a dataset. A new dataset has one branch, and its commit has no parent. */
    public boolean isEmpty(String dataset) {
        var heads = branches(dataset).values().stream().map(Ref::commit).distinct().toList();
        return heads.size() == 1 && commit(dataset, heads.getFirst()).parents().isEmpty();
    }

    /** Test if an operation of this service made the dataset that has this name now. */
    // [impl->dsn~named-operations~1]
    public boolean isMadeBy(String dataset, String operation) {
        return get(path(dataset, "/version/operations/" + operation), Known.class).madeDataset();
    }

    /**
     * Open an operation for an attempt. After this, no older attempt can save. The dataset does not need to exist.
     *
     * @return the commit of the operation, or empty
     */
    // [impl->dsn~named-operations~1]
    public Optional<UUID> open(String dataset, Operation operation) {
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        try (var answer = send(HttpMethod.PUT, path(dataset, "/version/operations/" + operation.name()), headers, JSON.writeValueAsBytes(new Attempt(operation.attempt())))) {
            return Optional.ofNullable(answer.json(Saved.class).commit());
        }
    }

    public static String graphParameters(List<Node> graphs) {
        var parameters = new StringBuilder();
        graphs.forEach(graph -> parameters.append("&graph=").append(encode(graph.toString())));
        return parameters.toString();
    }

    public static Changes changes(Answer answer) {
        try (var in = answer.body()) {
            return Blobs.readChanges(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Ask for a merge, but only for references to its complete new graphs and to its replaced large graphs. */
    // [impl->dsn~graph-references~2]
    public Answer tryMerge(String path, HttpHeaders headers, byte[] body) {
        var all = new HttpHeaders();
        all.addAll(headers);
        all.set(VersionHeaders.REFERENCES, "true");
        return send(HttpMethod.POST, path, all, body);
    }

    /** The changes of a merge. This service reads the statements of a reference only if it uses them. */
    // [impl->dsn~graph-references~2]
    public Changes mergeChanges(String dataset, Answer trial) {
        var from = UUID.fromString(trial.header(VersionHeaders.FROM));
        var head = trial.commit();
        try (var in = trial.body()) {
            return Blobs.readChanges(in, new Blobs.References<Supplier<Graph>>() {
                @Override
                public Supplier<Graph> find(Node name, int statements) {
                    return () -> graph(dataset, from, name);
                }

                // [impl->dsn~replaced-graphs~1]
                @Override
                public void replace(Changes changes, Node name, int deletions, int additions) {
                    changes.refer(name, deletions, additions, () -> graph(dataset, head, name), () -> graph(dataset, from, name));
                }
            });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
