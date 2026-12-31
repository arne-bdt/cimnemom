package io.github.arnebdt.cimnemom.powsybl;

import io.github.arnebdt.cimnemom.web.ServiceClient;
import java.util.concurrent.Semaphore;
import java.util.zip.ZipOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.Deflater;
import java.io.UncheckedIOException;
import java.io.ByteArrayOutputStream;
import eu.neverblink.jelly.convert.jena.riot.JellyLanguage;
import eu.neverblink.jelly.convert.jena.sparql.JellySparqlLanguage;
import io.github.arnebdt.cimnemom.web.VersionHeaders;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.rdfpatch.RDFPatchOps;
import org.apache.jena.rdfpatch.changes.RDFChangesBase;
import org.apache.jena.riot.rowset.RowSetReaderRegistry;
import org.apache.jena.sparql.exec.RowSet;
import org.apache.jena.sparql.util.Context;
import org.apache.jena.sys.JenaSystem;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** The HTTP interface of one dataset of the NMM service. */
// [impl->dsn~powsybl-queries~5]
public final class NmmClient {

    static {
        JenaSystem.init();
    }

    /**
     * The data for a calculation.
     *
     * @param commit       the version with the inputs, or null for the newest one of the branch
     * @param branch       the branch for the results, or null for the default branch
     * @param authorities  the authorities, or an empty list for all
     * @param scenarioTime the time, or null if the dataset contains only one
     * @param isIncomplete true if a missing model is not an error, for example the boundary of a test grid
     */
    public record Selection(String commit, String branch, List<String> authorities, Instant scenarioTime, boolean isIncomplete) {

        public Selection(String branch, List<String> authorities, Instant scenarioTime, boolean isIncomplete) {
            this(null, branch, authorities, scenarioTime, isIncomplete);
        }

        String parameters() {
            var text = new StringBuilder();
            authorities.forEach(authority -> text.append("&mas=").append(encode(authority)));
            if (scenarioTime != null) {
                text.append("&scenarioTime=").append(encode(scenarioTime.toString()));
            }
            return text.toString();
        }
    }

    /**
     * The selected data, from the report of the service.
     *
     * @param commit         all queries read this commit. Thus a change during the import has no effect.
     * @param missingObjects objects that a model uses, and that the valid version of a boundary does not contain
     */
    record Report(String commit, List<Item> models, List<Item> leftOut, List<Missing> missing, List<MissingObject> missingObjects) {
    }

    /** @param result true if a calculation makes this data, or null if the context does not contain it */
    record Item(String data, String profile, String mas, Instant scenarioTime, String revision, Boolean result, String reason) {

        /** The name of the graph with the header and the objects. */
        String file() {
            var parts = data.split(":", 3);
            return parts[0] + ":" + (parts[1].equals("model") ? "" : parts[1] + "-") + "file:" + parts[2];
        }

        /** The exact content that the calculation used. */
        String link() {
            return data + "#" + revision;
        }

        boolean isGrid() {
            return data.startsWith("cgmes:model:");
        }
    }

    record Missing(String model, String neededBy) {
    }

    record MissingObject(String object, String neededBy) {
    }

    private record Problem(String detail) {
    }

    private static final Logger LOG = LoggerFactory.getLogger(NmmClient.class);
    private static final JsonMapper JSON = JsonMapper.builder().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

    /** The queries at the same time of a program that uses this class without the module. */
    private static final int QUERY_THREADS = 8;
    /** The header with the key of a calculation. */
    static final String CALCULATION = "Cimnemom-Calculation";

    private final HttpClient http;
    private final String dataset;
    private final Supplier<Map.Entry<String, String>> login;
    private final Duration timeout;
    /** The places for the queries that operate at the same time. All calculations of the module share them. */
    private final Semaphore queries;
    private final int queryThreads;

    /**
     * @param http    use a {@link ServiceClient}, because other clients can lose the answer of a write
     * @param service the address of the service, for example https://nmm.example.org
     * @param token   gives the access token for each request, or null if the service has no login
     */
    public NmmClient(HttpClient http, URI service, String dataset, Supplier<String> token, Duration timeout) {
        this(http, service, dataset, timeout, new Semaphore(QUERY_THREADS), QUERY_THREADS, token == null ? null : () -> token.get() == null ? null : Map.entry("Authorization", "Bearer " + token.get()));
    }

    /** A client that can only read the data of one calculation, and only write its result. */
    // [impl->dsn~calculation-keys~5]
    static NmmClient forCalculation(HttpClient http, URI service, String dataset, String key, Duration timeout, Semaphore queries, int queryThreads) {
        var header = Map.entry(CALCULATION, key);
        return new NmmClient(http, service, dataset, timeout, queries, queryThreads, () -> header);
    }

    private NmmClient(HttpClient http, URI service, String dataset, Duration timeout, Semaphore queries, int queryThreads, Supplier<Map.Entry<String, String>> login) {
        this.http = http;
        this.dataset = service.toString().replaceFirst("/$", "") + "/" + encode(dataset);
        this.login = login;
        this.timeout = timeout;
        this.queries = queries;
        this.queryThreads = queryThreads;
    }

    static String encode(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private <T> HttpResponse<T> send(String path, HttpResponse.BodyHandler<T> handler, Consumer<HttpRequest.Builder> content) {
        var request = HttpRequest.newBuilder(URI.create(dataset + path)).timeout(timeout);
        var header = login == null ? null : login.get();
        if (header != null) {
            request.header(header.getKey(), header.getValue());
        }
        content.accept(request);
        try {
            return http.send(request.build(), handler);
        } catch (IOException e) {
            throw new NmmException("The NMM service does not answer: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new NmmException("The request to the NMM service was stopped.", e);
        }
    }

    private static String reason(int status, byte[] body) {
        var text = "The NMM service returned the status " + status;
        try {
            var detail = JSON.readValue(body, Problem.class).detail();
            return detail == null ? text + "." : text + ": " + detail;
        } catch (RuntimeException e) {
            return text + ".";
        }
    }

    Report context(Selection selection) {
        var response = send("/context?" + (selection.commit() != null ? "commit=" + encode(selection.commit()) : selection.branch() != null ? "branch=" + encode(selection.branch()) : "") + selection.parameters(),
                HttpResponse.BodyHandlers.ofByteArray(), request -> request.header("Accept", "application/json"));
        if (response.statusCode() != 200) {
            throw new NmmException(response.statusCode(), reason(response.statusCode(), response.body()));
        }
        return JSON.readValue(response.body(), Report.class);
    }

    /** Send a query. The reader gets the rows while they arrive. */
    <T> T query(Report report, Selection selection, String query, Function<RowSet, T> reader) {
        try {
            queries.acquire();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new NmmException("The request to the NMM service was stopped.", e);
        }
        try {
            return queryNow(report, selection, query, reader);
        } finally {
            queries.release();
        }
    }

    /** The largest number of queries that can operate at the same time. */
    int queryThreads() {
        return queryThreads;
    }

    private <T> T queryNow(Report report, Selection selection, String query, Function<RowSet, T> reader) {
        var type = JellySparqlLanguage.JELLY_SPARQL;
        var response = send("/sparql?view=files&commit=" + report.commit() + selection.parameters(), HttpResponse.BodyHandlers.ofInputStream(),
                request -> request.header("Accept", type.getHeaderString()).header("Content-Type", "application/sparql-query")
                        .POST(HttpRequest.BodyPublishers.ofString(query)));
        try (InputStream body = response.body()) {
            if (response.statusCode() != 200) {
                var reason = reason(response.statusCode(), body.readAllBytes());
                LOG.warn("{} It rejected this query: {}", reason, query);
                throw new NmmException(response.statusCode(), reason);
            }
            return reader.apply(RowSetReaderRegistry.getFactory(type).create(type).read(body, new Context()));
        } catch (IOException e) {
            throw new NmmException("The answer of the NMM service ended too early.", e);
        }
    }

    /** The differences of one graph between two commits. */
    record Differences(Set<Triple> additions, Set<Triple> deletions) {
    }

    /** @return nothing if the newer commit does not contain the older one */
    // [impl->dsn~powsybl-updates~5]
    Optional<Differences> differences(String older, String newer, String graph) {
        var response = send("/version/changes?commit=" + newer + "&since=" + older + "&graph=" + encode(graph), HttpResponse.BodyHandlers.ofInputStream(),
                request -> request.header("Accept", "application/rdf-patch"));
        try (InputStream body = response.body()) {
            if (response.statusCode() != 200) {
                throw new NmmException(response.statusCode(), reason(response.statusCode(), body.readAllBytes()));
            }
            if (!response.headers().firstValue("SPARQL-VC-Bases").orElse("").equals(older)) {
                return Optional.empty();
            }
            var result = new Differences(new HashSet<>(), new HashSet<>());
            RDFPatchOps.read(body).apply(new RDFChangesBase() {
                @Override
                public void add(Node g, Node s, Node p, Node o) {
                    result.additions().add(Triple.create(s, p, o));
                }

                @Override
                public void delete(Node g, Node s, Node p, Node o) {
                    result.deletions().add(Triple.create(s, p, o));
                }
            });
            return Optional.of(result);
        } catch (IOException e) {
            throw new NmmException("The answer of the NMM service ended too early.", e);
        }
    }

    /** Send new models to the newest commit of a branch. All documents together are one commit. */
    void send(Selection selection, List<byte[]> documents, String message) {
        var isOne = documents.size() == 1;
        var body = isOne ? documents.getFirst() : archive(documents);
        var response = send("/cimxml" + (selection.branch() == null ? "" : "?branch=" + encode(selection.branch())), HttpResponse.BodyHandlers.ofByteArray(),
                request -> request.header("Content-Type", isOne ? JellyLanguage.JELLY.getHeaderString() : "application/zip").header(VersionHeaders.MESSAGE, VersionHeaders.encode(message))
                        .POST(HttpRequest.BodyPublishers.ofByteArray(body)));
        if (response.statusCode() >= 300) {
            throw new NmmException(response.statusCode(), reason(response.statusCode(), response.body()));
        }
    }

    String dataset() {
        return dataset;
    }

    private static byte[] archive(List<byte[]> documents) {
        var out = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(out)) {
            // The services are near each other. Thus a compression needs more time than it saves.
            zip.setLevel(Deflater.NO_COMPRESSION);
            for (int i = 0; i < documents.size(); i++) {
                zip.putNextEntry(new ZipEntry(i + ".jelly"));
                zip.write(documents.get(i));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }
}
