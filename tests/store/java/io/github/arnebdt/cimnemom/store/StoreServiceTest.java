package io.github.arnebdt.cimnemom.store;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.arnebdt.cimnemom.data.Blobs;
import io.github.arnebdt.cimnemom.data.Database.DatabaseException;
import io.github.arnebdt.cimnemom.store.log.EventLog;
import io.github.arnebdt.cimnemom.store.log.EventLogs;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.MissingGraphException;
import io.github.arnebdt.cimnemom.web.Access;
import io.github.arnebdt.cimnemom.web.Access.Operation;
import io.github.arnebdt.cimnemom.web.Access.Rule;
import io.github.arnebdt.cimnemom.web.ServiceClient;
import io.github.arnebdt.cimnemom.web.VersionHeaders;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.NodeFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Sends requests to the store as a different service does, without the NMM service and without a database. */
class StoreServiceTest {

    private static final String JSON = "application/json";
    private static final String UPDATE = "application/sparql-update";
    private static final String OPEN = "urn:open";
    private static final String SECRET = "urn:secret";

    private static ConfigurableApplicationContext service;
    /** The error of the next changes in the database, or null. */
    private static volatile RuntimeException failure;

    private final HttpClient client = new ServiceClient();
    private String dataset;
    /** The permissions of the user, or null if the other service does not limit the request. */
    private String access;

    @BeforeAll
    static void start() {
        // The logs in this test are not the original objects. Thus the service must not compare them in its refresh.
        service = StoreApplication.application().initializers(context -> context.getBeanFactory().addBeanPostProcessor(new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String name) {
                return bean instanceof EventLogs ? failing(EventLogs.class, bean) : bean;
            }
        })).run("--server.port=0", "--store.database.url=memory:", "--store.refresh-interval=1h", "--store.temporary-data.min-statements=3");
    }

    private static <T> T failing(Class<T> type, Object target) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (proxy, method, arguments) -> {
            if (method.getName().equals("append") && failure != null) {
                throw failure;
            }
            try {
                var result = method.invoke(target, arguments);
                return result instanceof EventLog ? failing(EventLog.class, result) : result;
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        }));
    }

    @AfterAll
    static void stop() {
        service.close();
    }

    @BeforeEach
    void createDataset() throws Exception {
        dataset = "d" + UUID.randomUUID();
        assertThat(send("PUT", "/datasets/" + dataset, null, null).statusCode()).isEqualTo(201);
    }

    @AfterEach
    void repair() {
        failure = null;
    }

    private HttpResponse<String> send(String method, String path, String type, String body, String... headers) throws Exception {
        int port = ((WebServerApplicationContext) service).getWebServer().getPort();
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (type != null) {
            request.header("Content-Type", type);
        }
        if (access != null) {
            request.header(Access.HEADER, access);
        }
        if (headers.length > 0) {
            request.headers(headers);
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> version(String method, String path, String body) throws Exception {
        return send(method, "/" + dataset + "/version/" + path, body == null ? null : JSON, body);
    }

    private static JsonNode json(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isBetween(200, 299);
        return JsonMapper.shared().readTree(response.body());
    }

    private static void assertProblem(HttpResponse<String> response, int status, String code, String... parts) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        assertThat(response.headers().firstValue("Content-Type")).contains("application/problem+json");
        assertThat(JsonMapper.shared().readTree(response.body()).get("code").asString()).isEqualTo(code);
        for (var part : parts) {
            assertThat(response.body()).contains(part);
        }
    }

    private String update(String branch, String update) throws Exception {
        return json(send("POST", "/" + dataset + "/update?branch=" + branch, UPDATE, update)).get("id").asString();
    }

    private static String insert(String graph, int value) {
        return "INSERT DATA { GRAPH <" + graph + "> { <urn:s" + value + "> <urn:p> " + value + " } }";
    }

    private String head(String branch) throws Exception {
        return json(version("GET", "branches/" + branch, null)).get("commit").asString();
    }

    private String select(String query, String... headers) throws Exception {
        var response = send("GET", "/" + dataset + "/sparql?query=" + URLEncoder.encode(query, StandardCharsets.UTF_8), null, null,
                Stream.concat(Stream.of("Accept", "text/csv"), Stream.of(headers)).toArray(String[]::new));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return response.body().replace("\r\n", " ").strip();
    }

    private String values() throws Exception {
        return select("SELECT ?g ?o { GRAPH ?g { ?s ?p ?o } } ORDER BY ?g ?o");
    }

    private static String permission(String... graphs) {
        return new Access(Stream.of(graphs).map(graph -> new Rule(graph, List.of(), Set.of(Operation.values()))).toList()).encode();
    }

    // [utest->dsn~revert-link~1]
    // [utest->dsn~graph-permissions~1]
    @Test
    void aRevertNeedsThePermissionForAllItsData() throws Exception {
        update("main", insert(OPEN, 1));
        var both = update("main", insert(OPEN, 2) + " ; " + insert(SECRET, 3));
        var own = update("main", insert(OPEN, 4));

        access = permission(OPEN);
        var denied = version("POST", "revert", "{\"commit\":\"" + both + "\"}");
        assertProblem(denied, 403, "forbidden");
        assertThat(denied.body()).doesNotContain(SECRET);
        assertThat(head("main")).isEqualTo(own);

        // Without the member branch, the commit goes to the branch main.
        var reverted = json(version("POST", "revert", "{\"commit\":\"" + own + "\"}"));
        assertThat(reverted.get("reverts").asString()).isEqualTo(own);
        assertThat(head("main")).isEqualTo(reverted.get("id").asString());
        var again = version("POST", "revert", "{\"commit\":\"" + own + "\",\"branch\":\"main\"}");
        assertThat(again.statusCode()).isEqualTo(204);
        assertThat(again.headers().firstValue("ETag")).contains("\"" + head("main") + "\"");

        access = null;
        assertThat(values()).isEqualTo("g,o urn:open,1 urn:open,2 urn:secret,3");
        assertThat(json(version("POST", "revert", "{\"commit\":\"" + both + "\"}")).get("reverts").asString()).isEqualTo(both);
        assertThat(values()).isEqualTo("g,o urn:open,1");
    }

    /** The branch has no commits of its own. Thus the merge only moves it, but the data in it changes also. */
    // [utest->dsn~graph-permissions~1]
    @Test
    void aMergeThatOnlyMovesTheBranchNeedsThePermission() throws Exception {
        update("main", insert(OPEN, 1));
        json(version("POST", "branches", "{\"name\":\"work\",\"from\":\"main\"}"));
        update("work", insert(OPEN, 2));
        var before = head("main");
        var merge = "{\"into\":\"main\",\"from\":\"work\"}";
        access = permission(SECRET);
        assertProblem(version("POST", "merge", merge), 403, "forbidden");
        assertThat(head("main")).isEqualTo(before);
        access = permission(OPEN);
        assertThat(json(version("POST", "merge", merge)).get("result").asString()).isEqualTo("MOVED_BRANCH");
        assertThat(head("main")).isEqualTo(head("work")).isNotEqualTo(before);
        assertThat(json(version("POST", "merge", merge)).get("result").asString()).isEqualTo("NOTHING_TO_DO");
    }

    // [utest->dsn~error-responses~1]
    @Test
    void refusesIncorrectRequests() throws Exception {
        var commit = update("main", insert(OPEN, 1));
        for (var body : List.of("{\"into\":\"main\"}", "{\"from\":\"main\"}")) {
            assertProblem(version("POST", "merge", body), 400, "invalid", "into and from");
        }
        assertProblem(version("POST", "merge", "{\"into\":\"main\",\"from\":\"main\",\"ours\":[]}"), 400, "invalid", "trial");
        assertProblem(version("POST", "revert", "{\"branch\":\"main\"}"), 400, "invalid", "commit");
        assertProblem(version("POST", "revert", "{\"commit\":\"" + commit + "\",\"ours\":[]}"), 400, "invalid", "trial");
        assertProblem(version("POST", "branches", "{\"name\":\"a\",\"temporary\":true}"), 400, "invalid", "selects the name");
        assertProblem(version("POST", "branches", "{\"name\":\"a\",\"into\":\"main\"}"), 400, "invalid", "temporary");
        assertProblem(version("POST", "tags", "{}"), 400, "invalid", "name");
        assertProblem(send("POST", "/" + dataset + "/version/commits?branch=main&disable=urn:x", "text/rdf-patch", "TX . TC ."), 400, "invalid", "shapes");
        assertProblem(send("POST", "/" + dataset + "/version/commits?branch=main", "application/vnd.cimnemom.changes", "no changes"), 400, "invalid", "binary format");
        assertProblem(send("POST", "/" + dataset + "/version/copies?branch=main", "application/vnd.cimnemom.copies", "no copies"), 400, "invalid", "binary format");
        assertProblem(send("POST", "/" + dataset + "/update?branch=main&asOf=2026-01-01T00:00:00Z", UPDATE, insert(OPEN, 2)), 400, "invalid", "change only a branch");
        assertProblem(send("POST", "/" + dataset + "/update", "application/x-www-form-urlencoded", "trial=true&update=" + URLEncoder.encode(insert(OPEN, 2), StandardCharsets.UTF_8)),
                400, "invalid", "in the address");
        assertProblem(send("POST", "/" + dataset + "/sparql", "application/sparql-query", " "), 400, "invalid", "no body");
        assertProblem(send("GET", "/" + dataset + "/data?default&prefix=urn:", null, null), 400, "invalid", "prefix");
        assertThat(head("main")).isEqualTo(commit);
        assertThat(values()).isEqualTo("g,o urn:open,1");
    }

    // [utest->dsn~error-responses~1]
    @Test
    void refusesUnknownFormats() throws Exception {
        for (var type : List.of("application/ld+json", "turtle")) {
            assertProblem(send("PUT", "/" + dataset + "/data?default", type, ""), 415, "invalid");
        }
        update("main", insert(OPEN, 1));
        for (var accept : List.of("text/html", "csv", "text/csv;q=0")) {
            var response = send("GET", "/" + dataset + "/sparql?query=ASK%7B%7D", null, null, "Accept", accept);
            assertThat(response.statusCode()).as(accept + response.body()).isEqualTo(406);
        }
    }

    // [utest->dsn~version-parameters~2]
    @Test
    void aNameCanBeABranchATagOrACommit() throws Exception {
        var first = update("main", insert(OPEN, 1));
        assertThat(json(version("POST", "tags", "{\"name\":\"v1\"}")).get("commit").asString()).isEqualTo(first);
        update("main", insert(OPEN, 2));
        assertThat(json(version("GET", "tags/v1", null)).get("commit").asString()).isEqualTo(first);
        assertProblem(version("GET", "tags/main", null), 404, "not_found");
        for (var from : List.of("v1", first)) {
            var name = "b" + UUID.randomUUID();
            assertThat(json(version("POST", "branches", "{\"name\":\"" + name + "\",\"from\":\"" + from + "\"}")).get("commit").asString()).isEqualTo(first);
        }
        assertProblem(version("POST", "branches", "{\"name\":\"other\",\"from\":\"absent\"}"), 404, "not_found", "no branch, no tag and no commit absent");
        assertProblem(version("POST", "branches", "{\"name\":\"other\",\"from\":\"" + UUID.randomUUID() + "\"}"), 404, "not_found");
        assertProblem(version("GET", "branches/other", null), 404, "not_found");
    }

    private static <T extends RuntimeException> T create(Class<T> type, Class<?>[] parameters, Object... values) throws Exception {
        var constructor = type.getDeclaredConstructor(parameters);
        constructor.setAccessible(true);
        return constructor.newInstance(values);
    }

    /** The user must know if a second attempt is useful, and if the change possibly had an effect. */
    // [utest->dsn~error-responses~1]
    // [utest->dsn~graph-files~3]
    @Test
    void anErrorOfTheDatabaseChangesNothing() throws Exception {
        var before = update("main", insert(OPEN, 1));
        var failures = Map.of(
                create(EventLog.OutdatedException.class, new Class<?>[] {Throwable.class}, (Object) null), "busy",
                create(EventLog.MissingCopyException.class, new Class<?>[0]), "busy",
                new MissingGraphException("A graph is missing."), "busy",
                new DatabaseException(new SQLException("password of the database")), "database");
        for (var entry : failures.entrySet()) {
            failure = entry.getKey();
            var response = send("POST", "/" + dataset + "/update", UPDATE, insert(OPEN, 2));
            assertProblem(response, 503, entry.getValue());
            assertThat(response.body()).doesNotContain("password");
            assertThat(head("main")).isEqualTo(before);
            assertThat(values()).isEqualTo("g,o urn:open,1");
        }
        // The operator must do something, and a repetition does not help.
        // [utest->dsn~temporary-limits~1]
        failure = new DatabaseException(new SQLException("password of the database", "53100"));
        var full = send("POST", "/" + dataset + "/update", UPDATE, insert(OPEN, 2));
        assertProblem(full, 507, "no_space", "The disk of the database is full");
        assertThat(full.body()).doesNotContain("password");
        failure = null;
        update("main", insert(OPEN, 3));
        assertThat(values()).isEqualTo("g,o urn:open,1 urn:open,3");
    }

    private HttpResponse<byte[]> sendBytes(String path, String type, byte[] body, String... headers) throws Exception {
        int port = ((WebServerApplicationContext) service).getWebServer().getPort();
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/" + dataset + path)).header("Content-Type", type).POST(HttpRequest.BodyPublishers.ofByteArray(body));
        if (access != null) {
            request.header(Access.HEADER, access);
        }
        if (headers.length > 0) {
            request.headers(headers);
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private void assertRefused(String merged, byte[] changes, int status, String text, String... headers) throws Exception {
        var response = sendBytes("/version/commits?branch=main" + merged, VersionHeaders.CHANGES, changes, headers);
        assertThat(response.statusCode()).isEqualTo(status);
        assertThat(new String(response.body(), StandardCharsets.UTF_8)).contains(text).doesNotContain("urn:s9");
    }

    private static byte[] reference(String graph, int statements) {
        var changes = new Changes();
        changes.refer(NodeFactory.createURI(graph), statements, () -> {
            throw new IllegalStateException("Nobody must read this graph.");
        });
        var out = new ByteArrayOutputStream();
        Blobs.writeChanges(changes, out);
        return out.toByteArray();
    }

    // [utest->dsn~graph-references~2]
    // [utest->dsn~graph-permissions~1]
    @Test
    void aServiceSavesANewGraphWithItsName() throws Exception {
        var first = update("main", insert(OPEN, 1));
        var branch = json(version("POST", "branches", "{\"temporary\":true}")).get("name").asString();
        update(branch, insert(SECRET, 2) + " ; " + insert(SECRET, 3) + " ; " + insert(SECRET, 9) + " ; " + insert("urn:small", 4));
        var from = head(branch);
        var merge = ("{\"into\":\"main\",\"from\":\"" + branch + "\"}").getBytes(StandardCharsets.UTF_8);

        var complete = sendBytes("/version/merge?trial=true", JSON, merge);
        assertThat(Blobs.readChanges(new ByteArrayInputStream(complete.body())).additions()).isEqualTo(4);
        var trial = sendBytes("/version/merge?trial=true", JSON, merge, VersionHeaders.REFERENCES, "true");
        var names = new HashMap<String, Integer>();
        var changes = Blobs.readChanges(new ByteArrayInputStream(trial.body()), (name, statements) -> {
            names.put(name.getURI(), statements);
            return GraphMemFactory::empty;
        });
        assertThat(names).isEqualTo(Map.of(SECRET, 3));
        assertThat(changes.graphs().get(NodeFactory.createURI("urn:small")).additions()).hasSize(1);

        var merged = "&merged=" + from;
        var valid = reference(SECRET, 3);
        // Only the other service sets the header. It never sends this header of a user.
        assertRefused(merged, valid, 400, "Only the merge of a service");
        assertRefused("", valid, 400, "Only the merge of a service", VersionHeaders.REFERENCES, "true");
        for (var wrong : List.of(reference(SECRET, 2), reference(SECRET, 0), reference("urn:absent", 3), reference("urn:absent", 0))) {
            assertRefused(merged, wrong, 400, "does not contain this version", VersionHeaders.REFERENCES, "true");
        }
        assertRefused("&merged=" + first, reference(OPEN, 1), 400, "contains the", VersionHeaders.REFERENCES, "true");
        assertRefused("&merged=" + UUID.randomUUID(), valid, 404, "no commit", VersionHeaders.REFERENCES, "true");
        // The permissions apply to the statements of the graph.
        access = permission(OPEN);
        assertRefused(merged, valid, 403, "permission", VersionHeaders.REFERENCES, "true");
        access = new Access(List.of(new Rule("**", List.of(), Set.of(Operation.READ, Operation.UPDATE)))).encode();
        assertRefused(merged, valid, 403, "CREATE", VersionHeaders.REFERENCES, "true");
        access = null;
        assertThat(head("main")).isEqualTo(first);

        var saved = sendBytes("/version/commits?branch=main" + merged, VersionHeaders.CHANGES, valid, VersionHeaders.REFERENCES, "true");
        assertThat(saved.statusCode()).isEqualTo(201);
        assertThat(values()).isEqualTo("g,o urn:open,1 urn:secret,2 urn:secret,3 urn:secret,9");
        // The branch contains the graph now. A reference must not replace it.
        update(branch, insert("urn:small", 5));
        assertRefused("&merged=" + head(branch), valid, 400, "cannot create it", VersionHeaders.REFERENCES, "true");
    }

    private static byte[] replacement(String graph, int deletions, int additions) {
        var changes = new Changes();
        changes.refer(NodeFactory.createURI(graph), deletions, additions, GraphMemFactory::empty, GraphMemFactory::empty);
        var out = new ByteArrayOutputStream();
        Blobs.writeChanges(changes, out);
        return out.toByteArray();
    }

    // [utest->dsn~replaced-graphs~1]
    // [utest->dsn~graph-permissions~1]
    @Test
    void aServiceSavesTheChangeOfALargeGraphWithItsNumbers() throws Exception {
        var values = IntStream.range(0, 1500).mapToObj(i -> "<urn:v" + i + "> <urn:p> " + i).collect(Collectors.joining(" . "));
        var head = update("main", "INSERT DATA { GRAPH <" + SECRET + "> { " + values + " } }");
        var branch = json(version("POST", "branches", "{\"temporary\":true}")).get("name").asString();
        update(branch, "DELETE { GRAPH <" + SECRET + "> { ?s ?p ?o } } INSERT { GRAPH <" + SECRET + "> { ?s ?p ?n } } WHERE { GRAPH <" + SECRET + "> { ?s ?p ?o FILTER(?o >= 100) BIND(?o + 5000 AS ?n) } }");
        var from = head(branch);
        var merge = ("{\"into\":\"main\",\"from\":\"" + branch + "\"}").getBytes(StandardCharsets.UTF_8);
        // A client of an earlier version gets the statements.
        var complete = Blobs.readChanges(new ByteArrayInputStream(sendBytes("/version/merge?trial=true", JSON, merge, VersionHeaders.REFERENCES, "true").body()));
        assertThat(complete.additions()).isEqualTo(1400);
        var trial = sendBytes("/version/merge?trial=true", JSON, merge, VersionHeaders.REFERENCES, VersionHeaders.ALL_REFERENCES);
        var valid = replacement(SECRET, 1400, 1400);
        assertThat(trial.body()).isEqualTo(valid);

        var merged = "&merged=" + from;
        var headers = new String[] {VersionHeaders.REFERENCES, VersionHeaders.ALL_REFERENCES, "If-Match", "\"" + head + "\""};
        assertRefused(merged, valid, 400, "Only the merge of a service");
        assertRefused(merged, valid, 400, "needs the header If-Match", VersionHeaders.REFERENCES, VersionHeaders.ALL_REFERENCES);
        for (var wrong : List.of(replacement(SECRET, 1400, 1399), replacement(SECRET, 1, 1400), replacement("urn:absent", 0, 0), replacement("urn:absent", 1, 1))) {
            assertRefused(merged, wrong, 400, "does not contain this change", headers);
        }
        access = permission(OPEN);
        assertRefused(merged, valid, 403, "permission", headers);
        access = new Access(List.of(new Rule("**", List.of(), Set.of(Operation.READ, Operation.CREATE)))).encode();
        assertRefused(merged, valid, 403, "UPDATE", headers);
        access = null;
        assertThat(head("main")).isEqualTo(head);

        assertThat(sendBytes("/version/commits?branch=main" + merged, VersionHeaders.CHANGES, valid, headers).statusCode()).isEqualTo(201);
        assertThat(select("SELECT (COUNT(*) AS ?n) (MIN(?o) AS ?min) (MAX(?o) AS ?max) { GRAPH <" + SECRET + "> { ?s ?p ?o } }")).isEqualTo("n,min,max 1500,0,6499");
        // The branch is different now, thus the reference to the old change is wrong.
        assertRefused(merged, valid, 412, "", headers);
    }

    // [utest->dsn~background-saving~2]
    // [utest->dsn~saving-state~1]
    @Test
    void savesInTheBackgroundOnlyIfTheClientSelectsIt() throws Exception {
        var patch = "TX .\nA <urn:s> <urn:p> \"1\" <" + OPEN + "> .\nTC .\n";
        var type = "text/rdf-patch";
        var commits = "/" + dataset + "/version/commits";
        assertProblem(send("POST", commits + "?branch=main&save=later", type, patch), 400, "invalid", "background");
        // The client finds the commit with the operation. Thus the commit must not disappear.
        assertProblem(send("POST", commits + "?branch=main&save=background", type, patch, "SPARQL-VC-Operation", "run/1;attempt=1"), 400, "invalid", "operation");
        var response = send("POST", commits + "?branch=main&save=background", type, patch);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
        var id = json(response).get("id").asString();
        assertThat(response.headers().firstValue("Location")).contains(commits + "/" + id + "/saving");
        assertThat(json(send("GET", commits + "/" + id + "/saving?wait=60", null, null)).toString()).isEqualTo("{\"commit\":\"" + id + "\",\"state\":\"SAVED\"}");
        // The change has no effect.
        assertThat(send("POST", commits + "?branch=main&save=background", type, patch).statusCode()).isEqualTo(204);
        assertProblem(send("GET", commits + "/" + id + "/saving?wait=61", null, null), 400, "invalid", "60");
        assertProblem(send("GET", commits + "/" + UUID.randomUUID() + "/saving", null, null), 404, "not_found");
        var branch = json(version("POST", "branches", "{\"temporary\":true}")).get("name").asString();
        var edit = send("POST", commits + "?save=background&branch=" + branch, type, patch.replace("\"1\"", "\"2\""));
        assertThat(edit.statusCode()).isEqualTo(201);
        assertProblem(send("GET", commits + "/" + json(edit).get("id").asString() + "/saving", null, null), 400, "invalid");
    }

    /** The object urn:s2 has no value for urn:v. Thus no comparison with this value agrees. */
    // [utest->dsn~correct-filters~1]
    @Test
    void aComparisonWithoutAValueFindsNothing() throws Exception {
        update("main", "INSERT DATA { GRAPH <" + OPEN + "> { <urn:s1> a <urn:T> ; <urn:v> <urn:o1> . <urn:s2> a <urn:T> . <urn:o1> <urn:k> 1 . <urn:o2> <urn:k> 2 } }");
        var optional = "?s a <urn:T> OPTIONAL { ?s <urn:v> ?v } OPTIONAL { ?x <urn:k> ?y FILTER(?x = ?v) }";
        var union = "{ ?a <urn:v> ?x } UNION { ?b <urn:k> ?y } FILTER(?a = ?b)";
        var branch = json(version("POST", "branches", "{\"temporary\":true}")).get("name").asString();
        for (var name : List.of("main", branch)) {
            assertThat(select("SELECT ?s ?x { GRAPH <" + OPEN + "> { " + optional + " } } ORDER BY ?s", "SPARQL-VC-Branch", name)).isEqualTo("s,x urn:s1,urn:o1 urn:s2,");
            assertThat(select("SELECT * { GRAPH <" + OPEN + "> { " + union + " } GRAPH ?g { } }", "SPARQL-VC-Branch", name)).isEqualTo("a,x,b,y,g");
        }

        var shape = "PREFIX sh: <http://www.w3.org/ns/shacl#> <urn:shape> a sh:NodeShape ; sh:targetClass <urn:T> ; sh:sparql [ sh:select "
                + "\"SELECT $this ?value { " + optional.replace("?s ", "$this ") + " FILTER(BOUND(?x)) BIND(?x AS ?value) }\" ] .";
        var report = send("POST", "/" + dataset + "/shacl?graph=" + OPEN, "text/turtle", shape, "Accept", "application/n-triples");
        assertThat(report.statusCode()).as(report.body()).isEqualTo(200);
        assertThat(report.body()).contains("focusNode> <urn:s1>").doesNotContain("focusNode> <urn:s2>");

        update("main", "WITH <" + OPEN + "> INSERT { ?s <urn:found> ?x } WHERE { " + optional + " }");
        update("main", "INSERT { GRAPH <" + OPEN + "> { ?a <urn:found> ?b } } WHERE { GRAPH <" + OPEN + "> { " + union + " } GRAPH ?g { } }; INSERT DATA { <urn:end> a <urn:T> }");
        assertThat(select("SELECT ?s ?x { GRAPH <" + OPEN + "> { ?s <urn:found> ?x } }")).isEqualTo("s,x urn:s1,urn:o1");
    }
}
