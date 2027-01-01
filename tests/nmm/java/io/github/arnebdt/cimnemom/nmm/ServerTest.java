package io.github.arnebdt.cimnemom.nmm;

import com.sun.net.httpserver.HttpServer;
import io.github.arnebdt.cimnemom.web.Access;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.json.JsonMapper;

import static io.github.arnebdt.cimnemom.nmm.CimXmlTest.M1;
import static io.github.arnebdt.cimnemom.nmm.CimXmlTest.M2;
import static io.github.arnebdt.cimnemom.nmm.CimXmlTest.difference;
import static io.github.arnebdt.cimnemom.nmm.CimXmlTest.full;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Tests all interfaces of the server with HTTP requests. */
@SpringBootTest(classes = NmmApplication.class, properties = {"spring.config.name=nmm",
        "nmm.schemas-directory=tests/nmm/resources/schemas/small"}, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ServerTest extends ServerTestBase {

    private static final String BOOK = "https://arne-bdt.github.io";
    @TempDir
    static Path maps;

    @DynamicPropertySource
    static void mapDirectory(DynamicPropertyRegistry registry) {
        registry.add("nmm.map-directory", () -> maps);
    }

    // [utest->dsn~datasets~5]
    @Test
    void managesDatasets() throws Exception {
        assertThat(send("GET", "/datasets", null).body()).contains(dataset);
        assertProblem(send("PUT", "/datasets/" + dataset + "?type=STUDY", null), 409, "exists");
        assertProblem(send("PUT", "/datasets/datasets?type=STUDY", null), 400, "invalid");
        assertProblem(send("PUT", "/datasets/a%20b?type=STUDY", null), 400, "invalid");
        assertProblem(send("GET", "/none/sparql?query=ASK%7B%7D", null), 404, "not_found");
        assertProblem(send("GET", "/a/b/c", null), 404, "invalid");
    }

    // [utest->dsn~map-delivery~1]
    @Test
    void sendsPartsOfTheMap() throws Exception {
        assertThat(send("GET", "/map.pmtiles", null).statusCode()).isEqualTo(404);
        Files.writeString(maps.resolve("map.pmtiles"), "0123456789");
        Files.writeString(maps.resolve("other.pmtiles"), "secret");
        var part = send("GET", "/map.pmtiles", null, "Range", "bytes=2-4");
        assertThat(part.statusCode()).isEqualTo(206);
        assertThat(part.body()).isEqualTo("234");
        assertThat(send("GET", "/other.pmtiles", null).statusCode()).isEqualTo(404);
        assertThat(send("GET", "/map.pmtiles", null, "Origin", "http://example.org").statusCode()).isEqualTo(403);
        // A new file has a new tag. Then the browser does not mix the parts of two files.
        Files.writeString(maps.resolve("map.pmtiles"), "01234567890");
        assertThat(send("GET", "/map.pmtiles", null).headers().firstValue("ETag")).isPresent()
                .isNotEqualTo(part.headers().firstValue("ETag"));
    }

    // [utest->dsn~sparql-interface~1]
    // [utest->dsn~sparql-query~1]
    @Test
    void answersQueriesInAllFormats() throws Exception {
        put(":a :p 1");
        var select = "/" + dataset + "/sparql?query=" + encode("SELECT * { GRAPH ?g { ?s :p ?o } }".replace(":p", "<http://example.org/p>"));
        assertThat(send("GET", select, null).headers().firstValue("Content-Type")).contains("application/sparql-results+json");
        for (var type : List.of("application/sparql-results+json", "application/sparql-results+xml", "text/csv", "text/tab-separated-values")) {
            var response = send("GET", select, null, "Accept", type);
            assertThat(response.headers().firstValue("Content-Type").orElseThrow()).startsWith(type);
            assertThat(response.body()).contains("http://example.org/a");
        }
        assertThat(send("GET", select, null, "Accept", "text/csv;q=0.5, application/sparql-results+xml").body()).startsWith("<?xml");
        assertThat(send("GET", select, null, "Accept", "text/html,*/*;q=0.8").statusCode()).isEqualTo(200);
        assertThat(send("GET", select, null, "Accept", "image/png").statusCode()).isEqualTo(406);
        var construct = send("POST", "/" + dataset + "/sparql", "CONSTRUCT { ?s ?p ?o } WHERE { GRAPH <http://example.org/g> { ?s ?p ?o } }", "Content-Type", "application/sparql-query",
                "Accept", "application/n-triples");
        assertThat(construct.body()).startsWith("<http://example.org/a> <http://example.org/p> \"1\"");
        var ask = send("POST", "/" + dataset + "/sparql", "query=" + encode("ASK { GRAPH ?g { ?s ?p 1 } }"), "Content-Type", "application/x-www-form-urlencoded");
        assertThat(ask.body()).contains("true");
        assertProblem(send("GET", "/" + dataset + "/sparql?query=SELECT", null), 400, "invalid");
        assertProblem(send("GET", "/" + dataset + "/sparql", null), 400, "invalid");
    }

    // [utest->dsn~sparql-interface~1]
    // [utest->dsn~default-graph~1]
    @Test
    void selectsTheGraphsOfAQuery() throws Exception {
        update("INSERT DATA { :d :p 0 GRAPH :g1 { :a :p 1 } GRAPH :g2 { :b :p 2 } }");
        var all = "SELECT (COUNT(*) AS ?n) { ?s :p ?o }";
        assertThat(query(all, "")).isEqualTo("n\n1\n");
        assertThat(query("SELECT (COUNT(*) AS ?n) { GRAPH ?g { ?s :p ?o } }", "")).isEqualTo("n\n2\n");
        assertThat(query(all, "&default-graph-uri=" + encode("http://example.org/g1"))).isEqualTo("n\n1\n");
        assertThat(query("SELECT (COUNT(*) AS ?n) FROM :g1 FROM :g2 { ?s :p ?o }", "")).isEqualTo("n\n2\n");
    }

    // [utest->dsn~sparql-query~1]
    @Test
    void stopsASlowQuery() throws Exception {
        var numbers = new StringBuilder(":a :p 0");
        for (int i = 1; i < 400; i++) {
            numbers.append(", ").append(i);
        }
        put(numbers.toString());
        var slow = "/" + dataset + "/sparql?query=" + encode("SELECT (COUNT(*) AS ?n) FROM <http://example.org/g> { ?a ?b ?c . ?d ?e ?f . ?g ?h ?i . ?j ?k ?l FILTER (?c + ?f + ?i + ?l = -1) }");
        assertProblem(send("GET", slow, null), 503, "timeout");
        assertProblem(update("INSERT { :x :y ?n } WHERE { SELECT (COUNT(*) AS ?n) { GRAPH :g { ?a ?b ?c . ?d ?e ?f . ?g ?h ?i . ?j ?k ?l } FILTER (?c + ?f + ?i + ?l = -1) } }"),
                503, "timeout");
        assertThat(query("SELECT (COUNT(*) AS ?n) { GRAPH :g { ?s ?p ?o } }", "")).isEqualTo("n\n400\n");
    }

    // [utest->dsn~sparql-parameters~1]
    @Test
    void aValueCannotChangeTheStructureOfAQuery() throws Exception {
        put(":a :name 'x' ; :size 5 . :b :name 'y'@de . :c :name 'secret'");
        var byName = "SELECT ?s { GRAPH :g { ?s :name $name } }";
        assertThat(query(byName, "&$name=" + encode("\"x\""))).isEqualTo("s\nhttp://example.org/a\n");
        assertThat(query(byName, "&$name=" + encode("'y'@de"))).isEqualTo("s\nhttp://example.org/b\n");
        assertThat(query("SELECT ?o { GRAPH ?g { $s :name ?o } }", "&$s=" + encode("<http://example.org/a>") + "&$g=" + encode("<http://example.org/g>"))).isEqualTo("o\nx\n");
        assertThat(query("SELECT ?s { GRAPH :g { ?s :size ?n FILTER(?n > ?min) } }", "&$min=4")).isEqualTo("s\nhttp://example.org/a\n");
        assertThat(query("SELECT ?s ?o { GRAPH :g { ?s :name ?o } }", "&$s=" + encode("<http://example.org/a>"))).isEqualTo("s,o\nhttp://example.org/a,x\n");
        assertThat(query("SELECT * { GRAPH :g { ?s :name ?o } }", "&$s=" + encode("<http://example.org/a>"))).isEqualTo("o\nx\n");
        // A value that looks like SPARQL is only a text. Text that is not one term is an error.
        var attack = "x\" } } UNION { GRAPH ?g { ?s ?p ?o } } #";
        assertThat(query(byName, "&$name=" + encode("\"" + attack.replace("\"", "\\\"") + "\""))).isEqualTo("s\n");
        for (var value : List.of("\"" + attack, "<http://example.org/a> ?p", "<urn:a> . ?s ?p ?o", "?other", "_:b", "[]", "", ":a", "<urn:a b>", "\"x\" \"y\"")) {
            assertProblem(send("GET", "/" + dataset + "/sparql?query=" + encode("PREFIX : <http://example.org/> " + byName) + "&$name=" + encode(value), null), 400, "invalid");
        }
        for (var parameter : List.of("$other=1", "$=1", encode("$a b") + "=1")) {
            assertProblem(send("GET", "/" + dataset + "/sparql?query=" + encode("PREFIX : <http://example.org/> " + byName) + "&" + parameter, null), 400, "invalid");
        }
        // The same rules apply to a form and to an update.
        var form = "update=" + encode("PREFIX : <http://example.org/> DELETE { GRAPH :g { $s :name ?old } } INSERT { GRAPH :g { $s :name $new } } WHERE { GRAPH :g { $s :name ?old } }")
                + "&" + encode("$s") + "=" + encode("<http://example.org/a>") + "&" + encode("$new") + "=" + encode("\"'; DROP ALL #\"");
        var changed = send("POST", "/" + dataset + "/update", form, "Content-Type", "application/x-www-form-urlencoded");
        assertThat(changed.statusCode()).as(changed.body()).isEqualTo(201);
        assertThat(query("SELECT ?n { GRAPH :g { ?s :name ?n } } ORDER BY ?n", "")).contains("DROP ALL", "secret").doesNotContain("x\n");
    }

    // [utest->dsn~sparql-parameters~1]
    @Test
    void manyValuesBecomeTheRowsOfAnEmptyBlock() throws Exception {
        put(":a :name 'x' ; :size 5 . :b :name 'y' ; :size 5 . :c :name 'z' ; :size 7");
        var two = "&$name=" + encode("\"x\"") + "&$name=" + encode("\"z\"");
        var select = "SELECT ?name { VALUES ?name { } GRAPH :g { ?s :name ?name } } ORDER BY ?name";
        assertThat(query(select, two)).isEqualTo("name\nx\nz\n");
        assertThat(query(select, "&$name=" + encode("\"y\""))).isEqualTo("name\ny\n");
        // A missing parameter finds nothing.
        assertThat(query(select, "")).isEqualTo("name\n");
        assertThat(query(select, "&$name=" + encode("\"x\") } #\"".replace("\"x\"", "\"x\\\"")))).isEqualTo("name\n");
        // More than one variable: the first values are one row, and so on.
        assertThat(query("SELECT ?name { VALUES (?name ?size) { } GRAPH :g { ?s :name ?name ; :size ?size } }", two + "&$size=5&$size=5")).isEqualTo("name\nx\n");
        // A block at the end, in a query inside a query, in EXISTS, and with a usual parameter.
        assertThat(query("SELECT ?name { GRAPH :g { ?s :name ?name } } ORDER BY ?name VALUES ?name { }", two)).isEqualTo("name\nx\nz\n");
        assertThat(query("SELECT * { { SELECT (COUNT(*) AS ?n) { VALUES ?name { } GRAPH :g { ?s :name ?name } } } }", two)).isEqualTo("n\n2\n");
        assertThat(query("SELECT ?size { GRAPH :g { ?s :size ?size ; :name ?name } FILTER EXISTS { VALUES ?name { } GRAPH :g { ?s :name ?name } } FILTER(?size > $min) }",
                two + "&$min=5")).isEqualTo("size\n7\n");
        var path = "/" + dataset + "/sparql?query=" + encode("PREFIX : <http://example.org/> ");
        assertProblem(send("GET", path + encode("SELECT * { GRAPH :g { ?s :name ?name } }") + two, null), 400, "invalid");
        assertProblem(send("GET", path + encode("SELECT * { VALUES (?name ?size) { } }") + two, null), 400, "invalid");
        assertProblem(send("GET", path + encode("SELECT * { VALUES (?name ?size) { } }") + two + "&$size=1", null), 400, "invalid");
        // Many values are possible in a form.
        var form = new StringBuilder("query=" + encode("SELECT (COUNT(*) AS ?n) { VALUES ?v { } }"));
        for (int i = 0; i < 5000; i++) {
            form.append("&%24v=").append(i);
        }
        assertThat(send("POST", "/" + dataset + "/sparql", form.toString(), "Content-Type", "application/x-www-form-urlencoded", "Accept", "text/csv").body()).contains("5000");
        var most = send("POST", "/" + dataset + "/sparql", form.append("&%24v=1".repeat(6000)).toString(), "Content-Type", "application/x-www-form-urlencoded");
        assertThat(most.statusCode()).as("Too many values must not disappear without an error").isBetween(400, 499);

        // An update without its parameter changes nothing. The graph from the request stays the same.
        var delete = "update=" + encode("PREFIX : <http://example.org/> DELETE { GRAPH :g { ?s :name ?name } } WHERE { VALUES ?name { } ?s :name ?name }")
                + "&using-graph-uri=" + encode("http://example.org/g");
        assertThat(send("POST", "/" + dataset + "/update", delete, "Content-Type", "application/x-www-form-urlencoded").statusCode()).isEqualTo(204);
        assertThat(send("POST", "/" + dataset + "/update", delete + two.replace("$", "%24"), "Content-Type", "application/x-www-form-urlencoded").statusCode()).isEqualTo(201);
        assertThat(query("SELECT ?name { GRAPH :g { ?s :name ?name } }", "")).isEqualTo("name\ny\n");
        var update = "update=" + encode("PREFIX : <http://example.org/> WITH :g DELETE { ?s :name ?name } INSERT { ?s :name $new } WHERE { ?s :name ?name }") + "&%24new=" + encode("'new'");
        assertThat(send("POST", "/" + dataset + "/update", update, "Content-Type", "application/x-www-form-urlencoded").statusCode()).isEqualTo(201);
        update = "update=" + encode("PREFIX : <http://example.org/> INSERT { GRAPH :g { :new :name $new } } USING NAMED :g WHERE { GRAPH ?g { ?s :name 'new' } }") + "&%24new=" + encode("'named'");
        assertThat(send("POST", "/" + dataset + "/update", update, "Content-Type", "application/x-www-form-urlencoded").statusCode()).isEqualTo(201);
        assertThat(query("SELECT ?name { GRAPH ?g { ?s :name ?name } } ORDER BY ?name", "")).isEqualTo("name\nnamed\nnew\n");
    }

    // [utest->dsn~shared-results~1]
    @Test
    void identicalQueriesShareTheResultOnlyWithTheSamePermissions() throws Exception {
        var numbers = new StringBuilder(":a :p 0");
        for (int i = 1; i < 300; i++) {
            numbers.append(", ").append(i);
        }
        put(numbers.toString());
        var slow = "SELECT (COUNT(*) AS ?n) { GRAPH ?g { ?a :p ?b . ?c :p ?d FILTER (?b + ?d >= $min) } }";
        double before = sharedQueries();
        try (var threads = Executors.newVirtualThreadPerTaskExecutor()) {
            // On a fast computer, the first query can end before the others start.
            for (int round = 0; round == 0 || round < 50 && sharedQueries() == before; round++) {
                var all = new ArrayList<Future<String>>();
                for (int i = 0; i < 24; i++) {
                    int min = i % 2 * 5000;
                    all.add(threads.submit(() -> query(slow, "&$min=" + min)));
                }
                for (int i = 0; i < 24; i++) {
                    assertThat(all.get(i).get()).isEqualTo(i % 2 == 0 ? "n\n90000\n" : "n\n0\n");
                }
            }
            assertThat(sharedQueries()).isGreaterThan(before);

            // The store gets the permissions in a header.
            var reader = new Access(List.of(new Access.Rule("**", List.of(), java.util.Set.of(Access.Operation.READ))));
            var path = "/" + dataset + "/sparql?$min=0&query=" + encode("PREFIX : <http://example.org/> " + slow);
            var none = new HashMap<Boolean, List<Future<String>>>(java.util.Map.of(true, new ArrayList<>(), false, new ArrayList<>()));
            for (int i = 0; i < 16; i++) {
                boolean isPermitted = i % 2 == 0;
                none.get(isPermitted).add(threads.submit(() -> sendToStore(path, "Accept", "text/csv", Access.HEADER,
                        isPermitted ? reader.encode() : Access.NONE.encode()).body()));
            }
            for (var answer : none.get(true)) {
                assertThat(answer.get()).contains("90000");
            }
            for (var answer : none.get(false)) {
                assertThat(answer.get()).doesNotContain("90000");
            }
        }
        // After a change, the same text has a new result.
        var text = "SELECT (COUNT(*) AS ?n) { GRAPH ?g { ?s :p ?o } }";
        assertThat(query(text, "")).isEqualTo("n\n300\n");
        put(":a :p 1");
        assertThat(query(text, "")).isEqualTo("n\n1\n");
        assertThat(query("SELECT (STRUUID() AS ?u) {}", "")).isNotEqualTo(query("SELECT (STRUUID() AS ?u) {}", ""));
    }

    private double sharedQueries() throws Exception {
        return sendToStore("/actuator/prometheus").body().lines().filter(line -> line.startsWith("cimnemom_queries_shared_total"))
                .mapToDouble(line -> Double.parseDouble(line.substring(line.lastIndexOf(' ')))).sum();
    }

    // [utest->dsn~no-remote-access~1]
    @Test
    void aQueryCannotLoadAJavaClass() throws Exception {
        put(":a :name 'x'");
        assertThat(query("SELECT (<java:org.apache.jena.sparql.function.library.now>() AS ?x) {}", "").strip()).isEqualTo("x");
        assertThat(query("SELECT * { GRAPH :g { ?s <java:org.apache.jena.sparql.pfunction.library.splitIRI> (?a ?b) } }", "").strip()).doesNotContain("example");
        // The usual functions of Jena operate.
        assertThat(query("SELECT (<http://jena.apache.org/ARQ/function#sha1sum>('x') AS ?x) {}", "")).contains("11f6ad8ec52a2984abaafd7c3b516503785c2072");
        assertThat(query("SELECT (<http://www.w3.org/2005/xpath-functions#upper-case>('x') AS ?x) {}", "")).isEqualTo("x\nX\n");
    }

    // [utest->dsn~no-remote-access~1]
    @Test
    void sendsNoRequestsToOtherServers() throws Exception {
        var requests = new AtomicInteger();
        var other = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        other.createContext("/", exchange -> {
            requests.incrementAndGet();
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        other.start();
        try {
            var url = "<http://localhost:" + other.getAddress().getPort() + "/x.ttl>";
            assertThat(send("GET", "/" + dataset + "/sparql?query=" + encode("SELECT * { SERVICE " + url + " { ?s ?p ?o } }"), null).statusCode()).isEqualTo(400);
            query("SELECT * { SERVICE SILENT " + url + " { ?s ?p ?o } }", "");
            query("SELECT * FROM " + url + " { ?s ?p ?o }", "");
            assertProblem(update("LOAD " + url), 400, "invalid");
            assertProblem(update("LOAD SILENT " + url + " INTO GRAPH :g"), 400, "invalid");
            assertThat(update("INSERT { :a :b ?s } WHERE { SERVICE " + url + " { ?s ?p ?o } }").statusCode()).isEqualTo(400);
            put(":a a :T");
            var rule = """
                    PREFIX sh: <http://www.w3.org/ns/shacl#> PREFIX owl: <http://www.w3.org/2002/07/owl#>
                    <urn:uuid:0> a owl:Ontology ; owl:imports %s .
                    [] a sh:NodeShape ; sh:targetClass <http://example.org/T> ; sh:sparql [ sh:select "SELECT $this { SERVICE %s { ?s ?p ?o } }" ] .
                    """.formatted(url, url);
            send("POST", "/" + dataset + "/shacl" + G.substring(5), rule, "Content-Type", TURTLE);
            assertThat(send("PUT", "/" + dataset + G, "{\"@context\": \"" + url.substring(1, url.length() - 1) + "\"}", "Content-Type", "application/ld+json").statusCode()).isEqualTo(415);
            assertThat(requests).hasValue(0);
        } finally {
            other.stop(0);
        }
    }

    // [utest->dsn~sparql-update~1]
    // [utest->dsn~sparql-interface~1]
    @Test
    void executesUpdates() throws Exception {
        var response = update("INSERT DATA { GRAPH :g { :a :p 1, 2 } } ; DELETE DATA { GRAPH :g { :a :p 1 } } ; INSERT DATA { GRAPH :h { :b :p 1 } }");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        assertThat(response.body()).contains("\"additions\":2", "\"message\":\"SPARQL update\"");
        assertThat(update("INSERT DATA { GRAPH :g { :a :p 2 } }").statusCode()).isEqualTo(204);
        assertThat(update("DROP GRAPH :h").body()).contains("\"deletions\":1", "\"additions\":0");
        assertThat(update("COPY :g TO :k").body()).contains("\"additions\":1");
        assertThat(update("CLEAR ALL").body()).contains("\"deletions\":2");
        assertThat(update("INSERT DATA { :a :p 1 }").statusCode()).isEqualTo(201);
        assertThat(update("DELETE WHERE { :a :p ?x }").statusCode()).isEqualTo(201);
        assertProblem(update("INSERT"), 400, "invalid");
        var form = send("POST", "/" + dataset + "/update", "update=" + encode("INSERT DATA { <urn:uuid:0> a <urn:uuid:1> }"), "Content-Type", "application/x-www-form-urlencoded");
        assertThat(form.statusCode()).isEqualTo(201);
    }

    // [utest->dsn~sparql-update~1]
    @Test
    void anUpdateUsesTheGraphsOfTheRequest() throws Exception {
        put(":a :p 1");
        var text = encode("INSERT { GRAPH <http://example.org/h> { ?s ?p ?o } } WHERE { ?s ?p ?o }");
        var response = send("POST", "/" + dataset + "/update", "update=" + text + "&using-graph-uri=" + encode("http://example.org/g"),
                "Content-Type", "application/x-www-form-urlencoded");
        assertThat(response.body()).contains("\"additions\":1");
    }

    // [utest->dsn~graph-store-interface~3]
    @Test
    void readsAndWritesGraphs() throws Exception {
        assertProblem(send("GET", "/" + dataset + G, null), 404, "not_found");
        var created = put(":a :p 'ä'");
        assertThat(created.statusCode()).isEqualTo(201);
        assertThat(created.headers().firstValue("Location")).contains("/" + dataset + "/version/commits/" + id(created));
        assertThat(send("GET", created.headers().firstValue("Location").orElseThrow(), null).body()).contains(id(created));
        assertThat(put(":a :p 'ä'").statusCode()).isEqualTo(204);
        assertThat(send("GET", "/" + dataset + G, null).body()).contains("\"ä\"");
        assertThat(send("GET", "/" + dataset + G, null, "Accept", "application/rdf+xml").body()).contains("rdf:RDF");
        assertThat(send("HEAD", "/" + dataset + G, null).statusCode()).isEqualTo(200);
        send("POST", "/" + dataset + G, "<http://example.org/b> <http://example.org/p> 1 .", "Content-Type", TURTLE);
        assertThat(query("SELECT (COUNT(*) AS ?n) { GRAPH :g { ?s ?p ?o } }", "")).isEqualTo("n\n2\n");
        send("PUT", "/" + dataset + "/data?default", "<http://example.org/c> <http://example.org/p> 1 .", "Content-Type", TURTLE);
        assertThat(send("GET", "/" + dataset + "/data?default", null).body()).contains("/c>");
        assertThat(send("GET", "/" + dataset + "/data", null, "Accept", "application/n-quads").body().lines().filter(l -> !l.contains("cgmes:schema"))).hasSize(3);
        var prefix = "/" + dataset + "/data?prefix=" + encode("http://example.org/") + "&prefix=none:";
        assertThat(send("GET", prefix, null, "Accept", "application/n-quads").body().lines()).hasSize(2).noneMatch(l -> l.contains("/c>"));
        assertThat(send("GET", "/" + dataset + "/data?prefix=none:", null, "Accept", "application/n-quads").body()).isEmpty();
        assertProblem(send("GET", prefix + "&default", null), 400, "invalid");
        assertThat(send("DELETE", "/" + dataset + G, null).statusCode()).isEqualTo(201);
        assertProblem(send("DELETE", "/" + dataset + G, null), 404, "not_found");
        assertProblem(put("not turtle"), 400, "invalid");
        assertThat(send("PUT", "/" + dataset + G, "x", "Content-Type", "text/plain2").statusCode()).isEqualTo(415);
        assertProblem(send("PUT", "/" + dataset + G, "x", "Content-Type", "turtle"), 415, "invalid");
        assertProblem(send("PUT", "/" + dataset + "/data?graph=x", "", "Content-Type", TURTLE), 400, "invalid");
        assertProblem(send("PUT", "/" + dataset + "/data", "", "Content-Type", TURTLE), 400, "invalid");
    }

    // [utest->dsn~version-parameters~2]
    @Test
    void usesTheVersionOfTheRequest() throws Exception {
        var one = put(":a :p 1", "SPARQL-VC-Author", "Zo%C3%AB", "SPARQL-VC-Message", "First 100% +1");
        assertThat(one.body()).contains("\"author\":\"Zoë\"", "\"message\":\"First 100% +1\"");
        var two = put(":a :p 2", "If-Match", "\"" + id(one) + "\"");
        assertThat(two.statusCode()).isEqualTo(201);
        assertProblem(put(":a :p 3", "If-Match", "\"" + id(one) + "\""), 412, "precondition_failed");
        var select = "SELECT ?o { GRAPH :g { ?s ?p ?o } }";
        assertThat(query(select, "")).isEqualTo("o\n2\n");
        assertThat(query(select, "&commit=" + id(one))).isEqualTo("o\n1\n");
        var time = one.body().replaceAll(".*\"time\":\"([^\"]*)\".*", "$1");
        assertThat(query(select, "&asOf=" + encode(time))).isEqualTo("o\n1\n");
        assertProblem(send("PUT", "/" + dataset + G + "&commit=" + id(one), "", "Content-Type", TURTLE), 400, "invalid");
        assertProblem(send("GET", "/" + dataset + G + "&branch=main&commit=" + id(one), null), 400, "invalid");
    }

    private HttpResponse<String> json(String path, String body) throws Exception {
        return send("POST", "/" + dataset + "/version" + path, body, "Content-Type", "application/json");
    }

    // [utest->dsn~version-interface~9]
    @Test
    void managesBranchesAndTags() throws Exception {
        var one = put(":a :p 1 . :b :p 1");
        assertThat(json("/branches", "{\"name\":\"work\"}").statusCode()).isEqualTo(201);
        assertThat(json("/tags", "{\"name\":\"v1\",\"from\":\"" + id(one) + "\"}").statusCode()).isEqualTo(201);
        assertProblem(json("/tags", "{\"name\":\"v1\"}"), 409, "exists");
        assertProblem(json("/tags", "{\"name\":\"a/b\"}"), 400, "invalid");
        assertProblem(json("/tags", "{\"name\":\"v2\",\"other\":1}"), 400, "invalid");
        assertProblem(json("/branches", "{\"name\":\"x\",\"from\":\"none\"}"), 404, "not_found");
        send("PUT", "/" + dataset + G + "&branch=work", "PREFIX : <http://example.org/> :a :p 2 . :b :p 1", "Content-Type", TURTLE);
        var two = put(":a :p 1 . :b :p 2");
        var contains = "/" + dataset + "/version/contains?id=";
        assertThat(send("GET", contains + id(one) + "&branch=work", null).body()).isEqualTo("{\"contains\":true}");
        assertThat(send("GET", contains + id(two) + "&branch=work", null).body()).isEqualTo("{\"contains\":false}");
        assertThat(send("GET", contains + id(two) + "&anyBranch=true", null).body()).isEqualTo("{\"contains\":true}");
        assertProblem(send("GET", contains + "00000000-0000-0000-0000-000000000000", null), 404, "not_found");
        assertProblem(send("GET", contains + "00000000-0000-0000-0000-000000000000&anyBranch=true", null), 404, "not_found");
        assertThat(query("SELECT ?o { GRAPH :g { ?s :p ?o } } ORDER BY ?s", "&branch=work")).isEqualTo("o\n2\n1\n");
        assertThat(query("SELECT ?o { GRAPH :g { ?s :p ?o } } ORDER BY ?s", "&tag=v1")).isEqualTo("o\n1\n1\n");
        var merged = json("/merge", "{\"into\":\"main\",\"from\":\"work\"}");
        assertThat(merged.body()).contains("\"result\":\"NEW_COMMIT\"");
        assertThat(query("SELECT ?o { GRAPH :g { ?s :p ?o } } ORDER BY ?s", "")).isEqualTo("o\n2\n2\n");
        assertThat(send("GET", "/" + dataset + "/version/refs", null).body()).contains("\"name\":\"work\"", "\"type\":\"tag\"");
        // A commit that only the branch "work" contains
        var three = id(send("PUT", "/" + dataset + G + "&branch=work", "PREFIX : <http://example.org/> :a :p 3 . :b :p 2", "Content-Type", TURTLE));
        assertThat(send("GET", contains + three, null).body()).isEqualTo("{\"contains\":false}");
        assertThat(send("GET", contains + three + "&anyBranch=true", null).body()).isEqualTo("{\"contains\":true}");
        assertThat(json("/tags", "{\"name\":\"v3\",\"from\":\"" + three + "\"}").statusCode()).isEqualTo(201);
        assertThat(send("DELETE", "/" + dataset + "/version/branches/work", null).statusCode()).isEqualTo(204);
        assertThat(send("GET", contains + three + "&anyBranch=true", null).body()).isEqualTo("{\"contains\":false}");
        assertProblem(send("DELETE", "/" + dataset + "/version/branches/main", null), 400, "invalid");
        assertThat(send("GET", "/" + dataset + "/version/history?limit=2", null).body().split("\"id\"")).hasSize(3);
        assertProblem(send("GET", "/" + dataset + "/version/history?limit=0", null), 400, "invalid");
    }

    // [utest->dsn~version-interface~9]
    // [utest->dsn~error-responses~1]
    @Test
    void reportsTheConflictsOfAMerge() throws Exception {
        put(":a :p 1");
        json("/branches", "{\"name\":\"work\"}");
        send("PUT", "/" + dataset + G + "&branch=work", "PREFIX : <http://example.org/> :a :p 2", "Content-Type", TURTLE);
        put(":a :p 3");
        var response = json("/merge", "{\"into\":\"main\",\"from\":\"work\"}");
        assertProblem(response, 409, "merge_conflict");
        assertThat(response.body()).contains("\"subject\":\"http://example.org/a\"", "\"predicate\":\"http://example.org/p\"");
    }

    // [utest->dsn~sparql-query~1]
    @Test
    void showsAStatementOfTwoSelectedGraphsOneTime() throws Exception {
        put(":a :p 1 . :b :p 2");
        send("PUT", "/" + dataset + "/data?graph=" + encode("http://example.org/h"), "PREFIX : <http://example.org/> :a :p 1 . :c :p 3", "Content-Type", TURTLE);
        var g = "&default-graph-uri=" + encode("http://example.org/g");
        var h = "&default-graph-uri=" + encode("http://example.org/h");
        var values = "SELECT ?o { ?s ?p ?o } ORDER BY ?o";
        assertThat(query(values, h)).isEqualTo("o\n1\n3\n");
        // A statement that is in the two graphs appears one time.
        assertThat(query(values, g + h + g)).isEqualTo("o\n1\n2\n3\n");
        assertThat(query("SELECT ?o FROM :g FROM :h { ?s ?p ?o } ORDER BY ?o", "")).isEqualTo("o\n1\n2\n3\n");
        var names = "SELECT DISTINCT ?g { { GRAPH ?g { ?s ?p ?o } } UNION { ?s ?p ?o BIND('default' AS ?g) } }";
        assertThat(query(names, "&named-graph-uri=" + encode("http://example.org/h") + "&named-graph-uri=" + encode("http://example.org/absent"))).isEqualTo("g\nhttp://example.org/h\n");
    }

    // [utest->dsn~changes-since~2]
    @Test
    void returnsTheChangesOfABranch() throws Exception {
        put(":a :p 1");
        json("/branches", "{\"name\":\"work\"}");
        send("PUT", "/" + dataset + G + "&branch=work", "PREFIX : <http://example.org/> :a :p 2", "Content-Type", TURTLE);
        var response = send("GET", "/" + dataset + "/version/changes?branch=work&since=main", null);
        assertThat(response.body()).contains("D <http://example.org/a> <http://example.org/p> 1 ", "A <http://example.org/a> <http://example.org/p> 2 ");
        assertThat(response.headers().firstValue("SPARQL-VC-Bases")).isPresent();
        assertThat(response.headers().firstValue("ETag")).isPresent();
        assertThat(send("GET", "/" + dataset + "/version/changes?branch=work&since=main&graph=" + encode("http://example.org/g"), null).body()).contains("A <http://example.org/a>");
        assertThat(send("GET", "/" + dataset + "/version/changes?branch=work&since=main&graph=" + encode("http://example.org/x"), null).body()).doesNotContain("A <http://example.org/a>");
        assertProblem(send("GET", "/" + dataset + "/version/changes?branch=work&since=none", null), 404, "not_found");
        assertProblem(send("GET", "/" + dataset + "/version/changes?branch=work", null), 400, "invalid");
    }

    // [utest->dsn~version-interface~9]
    @Test
    void transfersACommitAsRdfPatch() throws Exception {
        var commit = put(":a :p 1");
        var patch = send("GET", "/" + dataset + "/version/commits/" + id(commit) + "/changes", null).body();
        assertThat(patch).contains("A <http://example.org/a> <http://example.org/p>");
        json("/revert", "{\"commit\":\"" + id(commit) + "\"}");
        assertThat(query("SELECT * { GRAPH :g { ?s ?p ?o } }", "")).isEqualTo("s,p,o\n");
        var again = send("POST", "/" + dataset + "/version/commits", patch, "Content-Type", "text/rdf-patch");
        assertThat(again.statusCode()).as(again.body()).isEqualTo(201);
        assertThat(query("SELECT ?o { GRAPH :g { ?s ?p ?o } }", "")).isEqualTo("o\n1\n");
        assertProblem(send("POST", "/" + dataset + "/version/commits", "X y", "Content-Type", "text/rdf-patch"), 400, "invalid");
    }

    // [utest->dsn~patch-names~1]
    @Test
    void aPatchCanUseShortNames() throws Exception {
        var commits = "/" + dataset + "/version/commits";
        var patch = "TX .\nPA \"e\" <http://example.org/> .\nA e:s1 e:p 1 e:g .\nA e:s2 e:p 2 e:g .\nTC .\n";
        assertThat(send("POST", commits, patch, "Content-Type", "text/rdf-patch").statusCode()).isEqualTo(201);
        assertThat(query("SELECT ?s ?o { GRAPH :g { ?s :p ?o } } ORDER BY ?o", "")).isEqualTo("s,o\nhttp://example.org/s1,1\nhttp://example.org/s2,2\n");
        var rejected = send("POST", commits, "TX .\nA <urn:s> <urn:p> 3 <urn:g> .\nA e:s3 <urn:p> 3 <urn:g> .\nTC .\n", "Content-Type", "text/rdf-patch");
        assertProblem(rejected, 400, "invalid");
        assertThat(rejected.body()).contains("line: 3", "no row PA");
        assertThat(query("SELECT ?s { GRAPH <urn:g> { ?s ?p ?o } }", "")).isEqualTo("s\n");
    }

    // [utest->dsn~cimxml-interface~17]
    @Test
    void importsAndExportsModels() throws Exception {
        var first = load(full(M1, "a", false).getBytes(StandardCharsets.UTF_8), "application/xml");
        assertThat(first.statusCode()).as(first.body()).isEqualTo(201);
        assertThat(first.body()).contains("Import urn:uuid:" + M1);
        assertThat(load(difference(M2, M1, "a", "b").getBytes(StandardCharsets.UTF_8), "application/rdf+xml").statusCode()).isEqualTo(201);
        var part = "cgmes:model:EQ";
        var model = send("GET", "/" + dataset + "/cimxml?graph=" + encode(part), null);
        assertThat(model.body()).contains("md:FullModel rdf:about=\"urn:uuid:" + M2, ">b<");
        assertThat(model.headers().firstValue("Content-Disposition").orElseThrow()).contains("\"example.org_north_EQ_" + M2 + ".xml");
        var change = send("GET", "/" + dataset + "/cimxml?difference=true&graph=" + encode(part), null);
        assertThat(change.body()).contains("dm:DifferenceModel", ">a<", ">b<");
        var archive = client.send(request("GET", "/" + dataset + "/cimxml?difference=true", new byte[0]), HttpResponse.BodyHandlers.ofByteArray());
        try (var zip = new ZipInputStream(new ByteArrayInputStream(archive.body()))) {
            assertThat(zip.getNextEntry().getName()).endsWith("EQ_" + M2 + ".xml");
            assertThat(new String(zip.readAllBytes(), StandardCharsets.UTF_8)).contains("dm:DifferenceModel");
            assertThat(zip.getNextEntry()).isNull();
        }
        assertProblem(load(full(M2, "c", false).getBytes(StandardCharsets.UTF_8), "text/xml"), 409, "model_conflict");
        assertProblem(send("GET", "/" + dataset + "/cimxml?graph=" + encode("http://example.org/none"), null), 404, "not_found");
    }

    // [utest->dsn~cimxml-interface~17]
    @Test
    void importsAnArchiveInOneCommit() throws Exception {
        var m3 = "33333333-3333-4333-8333-333333333333";
        // The archive contains the documents in an incorrect sequence.
        var second = difference(m3, M2, "b", "c").replaceAll("(?s)<cim:Breaker.*?</cim:Breaker>", "");
        var response = load(zip(second, difference(M2, M1, "a", "b"), full(M1, "a", false)), "application/zip");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        assertThat(response.body()).contains("Import 3 models");
        assertThat(query("SELECT ?n { GRAPH <cgmes:model:EQ> { ?b <http://iec.ch/TC57/CIM100#IdentifiedObject.name> ?n } }", "")).isEqualTo("n\nc\n");
        assertThat(send("GET", "/" + dataset + "/version/history", null).body().split("\"id\"")).hasSize(4);
    }

    // [utest->dsn~cimxml-interface~17]
    @Test
    void rejectsIncorrectArchives() throws Exception {
        assertProblem(load("no archive".getBytes(StandardCharsets.UTF_8), "application/zip"), 400, "invalid");
        assertProblem(load(zip(full(M1, "a", true), "<a"), "application/zip"), 400, "invalid");
        assertProblem(load(zip(full(M1, "a".repeat(5_000_000), true)), "application/zip"), 413, "too_large");
        assertThat(send("GET", "/" + dataset + "/version/history", null).body().split("\"id\"")).hasSize(3);
    }

    // [utest->dsn~shacl-interface~3]
    @Test
    void validatesWithShacl() throws Exception {
        put(":a a :T ; :p 1 . :b a :T");
        var shapes = """
                PREFIX sh: <http://www.w3.org/ns/shacl#> PREFIX : <http://example.org/>
                :S a sh:NodeShape ; sh:targetClass :T ; sh:property [ sh:path :p ; sh:minCount 1 ] .""";
        var report = send("POST", "/" + dataset + "/shacl" + G.substring(5), shapes, "Content-Type", TURTLE);
        assertThat(report.statusCode()).as(report.body()).isEqualTo(200);
        assertThat(report.body()).contains("sh:conforms").contains("false").contains("sh:focusNode                  :b").doesNotContain(":a");
        send("PUT", "/" + dataset + "/data?graph=urn%3Auuid%3A0", shapes, "Content-Type", TURTLE);
        var stored = send("POST", "/" + dataset + "/shacl?shapes=urn%3Auuid%3A0&graph=http%3A%2F%2Fexample.org%2Fg", null, "Accept", "application/n-triples");
        assertThat(stored.body()).contains("<http://example.org/b>");
        assertProblem(send("POST", "/" + dataset + "/shacl" + G.substring(5), "", "Content-Type", TURTLE), 400, "invalid");
        assertProblem(send("POST", "/" + dataset + "/shacl" + G.substring(5), "[] <http://www.w3.org/ns/shacl#property> 5 .", "Content-Type", TURTLE), 400, "invalid");
    }

    // [utest->dsn~browser-protection~4]
    @Test
    void theBookCanOnlySendQueries() throws Exception {
        put(":a :p 1");
        var path = "/" + dataset + "/sparql?query=" + encode("ASK {}");
        var allowed = client.send(origin("GET", path, BOOK), HttpResponse.BodyHandlers.ofString());
        assertThat(allowed.statusCode()).isEqualTo(200);
        assertThat(allowed.headers().firstValue("Access-Control-Allow-Origin")).contains(BOOK);
        assertThat(client.send(origin("OPTIONS", path, BOOK), HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(204);
        var error = client.send(origin("GET", "/" + dataset + "/sparql?query=x", BOOK), HttpResponse.BodyHandlers.ofString());
        assertProblem(error, 400, "invalid");
        assertThat(error.headers().firstValue("Access-Control-Allow-Origin")).contains(BOOK);
        for (var other : List.of("https://evil.example", "null", "http://localhost:1")) {
            var response = client.send(origin("GET", path, other), HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(403);
            assertThat(response.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
        }
        assertThat(client.send(origin("DELETE", "/" + dataset + G, BOOK), HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(403);
        assertThat(client.send(origin("POST", "/" + dataset + "/update", BOOK), HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(403);
        assertThat(client.send(origin("DELETE", "/" + dataset + G, "http://localhost:" + port), HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(201);
    }

    private HttpRequest origin(String method, String path, String origin) {
        return request(method, path, new byte[0], "Origin", origin);
    }

    // [utest->dsn~browser-protection~4]
    @Test
    void acceptsOnlyConnectionsFromThisComputer() throws Exception {
        for (var card : Collections.list(NetworkInterface.getNetworkInterfaces())) {
            for (var address : Collections.list(card.getInetAddresses())) {
                if (!address.isLoopbackAddress()) {
                    assertThatThrownBy(() -> new Socket(address, port).close()).isInstanceOf(IOException.class);
                }
            }
        }
    }

    // [utest->dsn~browser-protection~4]
    @Test
    void rejectsOtherHostNames() throws Exception {
        try (var socket = new Socket(InetAddress.getLoopbackAddress(), port)) {
            OutputStream out = socket.getOutputStream();
            out.write("GET /datasets HTTP/1.1\r\nHost: evil.example\r\nConnection: close\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
            assertThat(new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8)).startsWith("HTTP/1.1 403").doesNotContain(dataset);
        }
        try (var socket = new Socket(InetAddress.getLoopbackAddress(), port)) {
            socket.getOutputStream().write("GET /actuator/health HTTP/1.1\r\nHost: 10.0.0.7\r\nConnection: close\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
            assertThat(new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8)).startsWith("HTTP/1.1 200");
        }
    }

    // [utest->dsn~cimxml-interface~17]
    @Test
    void handlesSpecialArchives() throws Exception {
        var archive = zip(full(M1, "a", false));
        assertProblem(load(Arrays.copyOf(archive, 300), "application/zip"), 400, "invalid");
        var out = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(out, StandardCharsets.ISO_8859_1)) {
            zip.putNextEntry(new ZipEntry("N\u00e4tz.zip"));
            zip.write(archive);
        }
        assertThat(load(out.toByteArray(), "application/zip").statusCode()).isEqualTo(201);
        assertThat(entries("")).containsExactly(M1 + ".xml");
    }

    // [utest->dsn~cimxml-interface~17]
    @Test
    void theClientTellsThePurposeOfAFile() throws Exception {
        var boundary = full(M1, "a", false).getBytes(StandardCharsets.UTF_8);
        client.send(request("POST", "/" + dataset + "/cimxml?kind=boundary", boundary, "Content-Type", "application/xml"), HttpResponse.BodyHandlers.ofString());
        assertProblem(send("GET", "/" + dataset + "/cimxml?graph=cgmes:model:EQ", null), 404, "not_found");
        var export = send("GET", "/" + dataset + "/cimxml?graph=cgmes:boundary:EQ", null);
        assertThat(export.statusCode()).isEqualTo(200);
        assertThat(export.body()).contains(M1);
        var unknown = client.send(request("POST", "/" + dataset + "/cimxml?kind=other", boundary, "Content-Type", "application/xml"), HttpResponse.BodyHandlers.ofString());
        assertProblem(unknown, 400, "invalid");
    }

    // [utest->dsn~cimxml-interface~17]
    @Test
    void theKeywordTellsThePurposeOfADataset() throws Exception {
        assertThat(load(CimXmlTest.dataset(M1, "BD", "a").getBytes(StandardCharsets.UTF_8), "application/xml").statusCode()).isEqualTo(201);
        update("PREFIX dcat: <http://www.w3.org/ns/dcat#> INSERT DATA { GRAPH <cgmes:boundary:EQ> { :x a :Y } }");
        var export = send("GET", "/" + dataset + "/cimxml?graph=cgmes:boundary:EQ", null);
        assertThat(export.statusCode()).as(export.body()).isEqualTo(200);
        assertThat(export.body()).contains("<dcat:Dataset", "<dcat:version>1.0.1</dcat:version>", "<dcat:previousVersion rdf:resource=\"urn:uuid:" + M1);
        // The official datatype of this time is xsd:dateTimeStamp.
        assertThat(query("SELECT (COUNT(*) AS ?n) { GRAPH ?g { ?s <http://www.w3.org/ns/dcat#startDate> ?t } "
                + "FILTER (?t < '2026-06-01T00:00:00Z'^^<http://www.w3.org/2001/XMLSchema#dateTimeStamp>) }", "")).isEqualTo("n\n1\n");
    }

    private static String modelOf(String document) {
        var id = java.util.regex.Pattern.compile("(?:FullModel|DifferenceModel|Dataset|DifferenceSet) rdf:about=\"urn:uuid:([^\"]*)").matcher(document);
        assertThat(id.find()).isTrue();
        return id.group(1) + ".xml";
    }

    private List<String> entries(String parameters) throws Exception {
        var response = client.send(request("GET", "/" + dataset + "/cimxml" + parameters, new byte[0]), HttpResponse.BodyHandlers.ofByteArray());
        assertThat(response.statusCode()).isEqualTo(200);
        var names = new ArrayList<String>();
        try (var zip = new ZipInputStream(new ByteArrayInputStream(response.body()))) {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                names.add(modelOf(new String(zip.readAllBytes(), StandardCharsets.UTF_8)));
            }
        }
        return names;
    }

    // [utest->dsn~cimxml-interface~17]
    @Test
    void aDifferenceArchiveContainsFullModelsForNewData() throws Exception {
        load(zip(full(M1, "a", false), full(M2, "b", false).replace("example.org/north", "example.org/south")), "application/zip");
        update("INSERT DATA { GRAPH <cgmes:model:EQ:example.org_south> { :x a <http://iec.ch/TC57/CIM100#Breaker> } }");
        var response = client.send(request("GET", "/" + dataset + "/cimxml?difference=true", new byte[0]), HttpResponse.BodyHandlers.ofByteArray());
        try (var zip = new ZipInputStream(new ByteArrayInputStream(response.body()))) {
            assertThat(zip.getNextEntry().getName()).endsWith("EQ_" + M1 + ".xml");
            assertThat(new String(zip.readAllBytes(), StandardCharsets.UTF_8)).contains("md:FullModel");
            zip.getNextEntry();
            assertThat(new String(zip.readAllBytes(), StandardCharsets.UTF_8)).contains("dm:DifferenceModel", "Supersedes rdf:resource=\"urn:uuid:" + M2);
        }
        // Without a change, a second export gives the same identifiers.
        assertThat(entries("")).hasSize(2).contains(M1 + ".xml").isEqualTo(entries(""));
    }

    // [utest->dsn~shacl-time-limit~2]
    @Test
    void stopsASlowValidation() throws Exception {
        var numbers = new StringBuilder(":a a :T ; :p 0");
        for (int i = 1; i < 400; i++) {
            numbers.append(", ").append(i);
        }
        put(numbers.toString());
        var shapes = """
                PREFIX sh: <http://www.w3.org/ns/shacl#> PREFIX : <http://example.org/>
                :S a sh:NodeShape ; sh:targetClass :T ; sh:sparql [ sh:select
                "SELECT $this { $this ?p1 ?a . ?s2 ?p2 ?b . ?s3 ?p3 ?c . ?s4 ?p4 ?d FILTER (?a + ?b + ?c + ?d = -1) }" ] .""";
        assertProblem(send("POST", "/" + dataset + "/shacl" + G.substring(5), shapes, "Content-Type", TURTLE), 503, "timeout");
    }

    // [utest->dsn~error-responses~1]
    @Test
    void acceptsALargeUpdateAsAForm() throws Exception {
        var update = "update=" + encode("INSERT DATA { <http://example.org/a> <http://example.org/p> '" + "x".repeat(3_000_000) + "' }");
        var response = send("POST", "/" + dataset + "/update", update, "Content-Type", "application/x-www-form-urlencoded");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        assertProblem(send("POST", "/" + dataset + "/version/commits", "TX .\nTA .\n", "Content-Type", "text/rdf-patch"), 400, "invalid");
    }

    // [utest->dsn~graph-store-interface~3]
    @Test
    void aRelativeIriDoesNotContainAPathOfTheServer() throws Exception {
        put("<rel> :p 1");
        update("INSERT DATA { <rel2> :p 1 }");
        assertThat(send("GET", "/" + dataset + "/data", null).body()).contains("rel").doesNotContain("file:");
    }

    // [utest->dsn~ui-delivery~3]
    @Test
    void suppliesTheWebInterface() throws Exception {
        var page = send("GET", "/", null);
        assertThat(page.statusCode()).isEqualTo(200);
        assertThat(page.headers().firstValue("Content-Type").orElseThrow()).startsWith("text/html");
        assertThat(page.headers().firstValue("Cache-Control").orElseThrow()).contains("no-cache");
        assertThat(send("GET", "/page.js", null).statusCode()).isEqualTo(200);
        assertProblem(send("GET", "/none", null), 404, "invalid");
        // A user can follow a link to the page. Other web pages cannot show it or read data.
        assertThat(send("GET", "/", null, "Sec-Fetch-Site", "cross-site", "Sec-Fetch-Dest", "document").statusCode()).isEqualTo(200);
        assertThat(send("GET", "/", null, "Sec-Fetch-Site", "cross-site", "Sec-Fetch-Dest", "iframe").statusCode()).isEqualTo(403);
        assertThat(send("GET", "/datasets", null, "Sec-Fetch-Site", "cross-site", "Sec-Fetch-Dest", "document").statusCode()).isEqualTo(403);
    }

    // [utest->dsn~ui-delivery~3]
    @Test
    void theBrowserKeepsAFileWithAHashInItsName() throws Exception {
        for (var file : List.of("/page-Ab12_cd9.js", "/style-Ab12_cd9.css")) {
            var answer = client.send(request("GET", file, new byte[0], "Accept-Encoding", "gzip"), HttpResponse.BodyHandlers.ofByteArray());
            assertThat(answer.headers().allValues("Cache-Control")).as(file).containsExactly("max-age=31536000, immutable");
            assertThat(answer.headers().firstValue("Content-Encoding")).as(file).contains("gzip");
            assertThat(answer.headers().firstValue("Vary").orElse("")).as(file).containsIgnoringCase("accept-encoding");
            var plain = send("GET", file, null);
            assertThat(plain.headers().firstValue("Content-Encoding")).as(file).isEmpty();
            assertThat(new String(new GZIPInputStream(new ByteArrayInputStream(answer.body())).readAllBytes(), StandardCharsets.UTF_8)).isEqualTo(plain.body());
            assertThat(answer.body().length).isLessThan(plain.body().length() / 2);
        }
        for (var file : List.of("/", "/index.html", "/page.js")) {
            assertThat(send("GET", file, null).headers().firstValue("Cache-Control").orElseThrow()).as(file).contains("no-cache").doesNotContain("immutable");
        }
        // After an update, an old page can request a file that does not exist now.
        var missing = send("GET", "/page-Ab12_cd0.js", null);
        assertProblem(missing, 404, "invalid");
        assertThat(missing.headers().firstValue("Cache-Control").orElse("")).doesNotContain("immutable");
    }

    /** The compression would hold the messages back until there is sufficient text. */
    // [utest->dsn~ui-delivery~3]
    @Test
    void theServiceDoesNotCompressEventsAndData() throws Exception {
        put(":a :b 1");
        var events = client.send(request("GET", "/" + dataset + "/models/events", new byte[0], "Accept-Encoding", "gzip"), HttpResponse.BodyHandlers.ofInputStream());
        try (var _ = events.body()) {
            assertThat(events.statusCode()).isEqualTo(200);
            assertThat(events.headers().firstValue("Content-Type").orElseThrow()).startsWith("text/event-stream");
            assertThat(events.headers().firstValue("Content-Encoding")).isEmpty();
        }
        var data = client.send(request("GET", "/" + dataset + "/data", new byte[0], "Accept-Encoding", "gzip"), HttpResponse.BodyHandlers.ofByteArray());
        assertThat(data.statusCode()).isEqualTo(200);
        assertThat(data.headers().firstValue("Content-Encoding")).isEmpty();
    }

    // [utest->dsn~browser-protection~4]
    @Test
    void otherWebPagesCannotStartRequests() throws Exception {
        assertThat(send("GET", "/datasets", null, "Sec-Fetch-Site", "cross-site").statusCode()).isEqualTo(403);
        assertThat(send("GET", "/datasets", null, "Sec-Fetch-Site", "none").statusCode()).isEqualTo(200);
        assertThat(client.send(origin("PUT", "/datasets/sparql", BOOK), HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(403);
    }

    private static final String NAME_RULE = """
            PREFIX sh: <http://www.w3.org/ns/shacl#> PREFIX : <http://example.org/> PREFIX cim: <http://iec.ch/TC57/CIM100#>
            :S a sh:NodeShape ; sh:targetSubjectsOf cim:IdentifiedObject.name ; sh:property :name .
            :name sh:path cim:IdentifiedObject.name ; sh:pattern "^a" ; sh:severity %s .""";

    private void shapes(String severity) throws Exception {
        assertThat(send("PUT", "/" + dataset + "/data?graph=urn%3Ashapes", NAME_RULE.formatted(severity), "Content-Type", TURTLE).statusCode())
                .isBetween(200, 204);
    }

    // [utest->dsn~import-validation~3]
    // [utest->dsn~disabled-shapes~2]
    @Test
    void anImportCanRequireCorrectData() throws Exception {
        shapes("sh:Violation");
        var path = "/" + dataset + "/cimxml?shapes=urn%3Ashapes";
        assertThat(send("POST", path, full(M1, "a", false), "Content-Type", "application/xml").statusCode()).isEqualTo(201);
        var before = send("GET", "/" + dataset + "/version/branches/main", null).body();
        var rejected = send("POST", path, full(M2, "b", false), "Content-Type", "application/xml");
        assertProblem(rejected, 422, "violations");
        assertThat(rejected.body()).contains("http://example.org/name").contains("\"count\"");
        assertThat(send("GET", "/" + dataset + "/version/branches/main", null).body()).isEqualTo(before);
        assertProblem(send("POST", path + "&disable=http%3A%2F%2Fexample.org%2Fnone", full(M2, "b", false), "Content-Type", "application/xml"), 400, "invalid");
        assertProblem(send("POST", "/" + dataset + "/cimxml?shapes=urn%3Anone", full(M2, "b", false), "Content-Type", "application/xml"), 404, "not_found");
        assertProblem(send("POST", "/" + dataset + "/cimxml?disable=urn%3Ax", full(M2, "b", false), "Content-Type", "application/xml"), 400, "invalid");
        assertThat(send("POST", path + "&disable=http%3A%2F%2Fexample.org%2Fname", full(M2, "b", false), "Content-Type", "application/xml").statusCode())
                .isEqualTo(201);
        // The rule stays active for all other requests.
        var check = "/" + dataset + "/shacl?shapes=urn%3Ashapes";
        assertThat(send("POST", check, null, "Accept", "application/n-triples").body()).contains("\"false\"");
        assertThat(send("POST", check + "&disable=http%3A%2F%2Fexample.org%2Fname", null, "Accept", "application/n-triples").body()).contains("\"true\"");
    }

    // [utest->dsn~import-validation~3]
    @Test
    void aWarningDoesNotStopAnImport() throws Exception {
        shapes("sh:Warning");
        assertThat(send("POST", "/" + dataset + "/cimxml?shapes=urn%3Ashapes", full(M1, "b", false), "Content-Type", "application/xml").statusCode())
                .isEqualTo(201);
    }

    // [utest->dsn~exchange-log~5]
    @Test
    void recordsImportsAndExports() throws Exception {
        var path = "/" + dataset + "/cimxml";
        assertThat(send("GET", path + "/log", null).body()).isEqualTo("[]");
        var commit = id(send("POST", path, full(M1, "a", false), "Content-Type", "application/xml", "SPARQL-VC-Author", "Ada"));
        send("POST", path, full(M1, "a", false), "Content-Type", "application/xml");
        send("POST", path, full(M1, "b", false), "Content-Type", "application/xml");
        send("POST", path, "<damaged", "Content-Type", "application/xml");
        send("GET", path, null);
        var log = JsonMapper.shared().readTree(send("GET", path + "/log", null).body());
        assertThat(log.values().stream().map(e -> e.get("type").asString() + " " + e.get("result").asString())).containsExactly(
                "EXPORT DONE", "IMPORT FAILED", "IMPORT FAILED", "IMPORT NO_CHANGE", "IMPORT DONE");
        assertThat(log.get(4).toString()).contains("Ada", commit, M1);
        assertThat(log.get(2).get("detail").asString()).contains("different content");
        assertThat(log.get(0).toString()).contains(commit, M1);
        assertThat(send("GET", path + "/log?limit=1", null).body()).contains("EXPORT").doesNotContain("IMPORT");
        assertProblem(send("GET", path + "/log?limit=0", null), 400, "invalid");
    }

    // [utest->dsn~cimxml-interface~17]
    @Test
    void theLimitAppliesToAllLevelsOfAnArchive() throws Exception {
        var out = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(out)) {
            for (int i = 0; i < 6; i++) {
                zip.putNextEntry(new ZipEntry(i + ".zip"));
                zip.write(zip(full(M1, "a" + " ".repeat(900_000), false)));
            }
        }
        assertProblem(load(out.toByteArray(), "application/zip"), 413, "too_large");
    }

    // [utest->dsn~managed-change~3]
    // [utest->dsn~info-merge~2]
    // [utest->dsn~model-export~8]
    @Test
    void onlyAnExportGivesAChangedModelANewIdentifier() throws Exception {
        load(full(M1, "a", false).getBytes(StandardCharsets.UTF_8), "application/xml");
        json("/branches", "{\"name\":\"work\"}");
        var insert = "INSERT DATA { GRAPH <cgmes:model:EQ> { :x a <http://iec.ch/TC57/CIM100#Breaker> ; :p %d } }";
        var changed = update(insert.formatted(1));
        assertThat(changed.statusCode()).as(changed.body()).isEqualTo(201);
        assertThat(changed.body()).contains("\"message\":\"SPARQL update\"");
        // The changed data is not an exchanged model.
        assertThat(modelIri()).isNull();
        entries("");
        assertThat(modelIri()).isNotEqualTo("urn:uuid:" + M1).startsWith("urn:uuid:");
        var supersedes = "SELECT ?old { GRAPH <cgmes:header:EQ> { ?m <http://iec.ch/TC57/61970-552/ModelDescription/1#Model.Supersedes> ?old } }";
        assertThat(query(supersedes, "")).isEqualTo("old\nurn:uuid:" + M1 + "\n");
        var work = send("POST", "/" + dataset + "/update?branch=work", "PREFIX : <http://example.org/> " + insert.formatted(1).replace(":x", ":y"),
                "Content-Type", "application/sparql-update", "SPARQL-VC-Author", "Zo%C3%AB");
        assertThat(work.body()).contains("Zoë");
        var trial = send("POST", "/" + dataset + "/version/merge?trial=true", "{\"into\":\"main\",\"from\":\"work\",\"ours\":[\"cgmes:model-info:\"]}",
                "Content-Type", "application/json");
        assertProblem(trial, 400, "invalid");
        var merged = json("/merge", "{\"into\":\"main\",\"from\":\"work\"}");
        assertThat(merged.statusCode()).as(merged.body()).isEqualTo(200);
        assertThat(merged.body()).contains("NEW_COMMIT", id(work), id(changed));
        assertThat(query("SELECT (COUNT(*) AS ?n) { GRAPH <cgmes:model:EQ> { ?s :p 1 } }", "")).isEqualTo("n\n2\n");
        assertThat(json("/merge", "{\"into\":\"main\",\"from\":\"work\"}").body()).contains("NOTHING_TO_DO");
        assertThat(json("/merge", "{\"into\":\"work\",\"from\":\"main\"}").body()).contains("MOVED_BRANCH");
        assertThat(update("CLEAR GRAPH <cgmes:model:EQ>").statusCode()).isEqualTo(201);
        assertThat(query("SELECT DISTINCT ?g { GRAPH ?g { ?s ?p ?o } FILTER (!STRSTARTS(STR(?g), 'cgmes:schema:')) }", "")).isEqualTo("g\ncgmes:profile-choices\n");
    }

    /** The identifier of the exchanged model, or null if the data changed after the last exchange. */
    private String modelIri() throws Exception {
        return query("SELECT ?m { GRAPH <cgmes:header:EQ> { ?m a <http://iec.ch/TC57/61970-552/ModelDescription/1#FullModel> } }", "").lines().skip(1).findFirst().orElse(null);
    }

    private String head() throws Exception {
        return send("GET", "/" + dataset + "/version/branches/main", null).body();
    }

    // [utest->dsn~trial~3]
    // [utest->dsn~managed-change~3]
    @Test
    void aTrialMakesNoCommitAndAChangeMakesOne() throws Exception {
        load(full(M1, "a", false).getBytes(StandardCharsets.UTF_8), "application/xml");
        var before = head();
        var text = "INSERT DATA { GRAPH <cgmes:model:EQ> { <urn:x:a> <urn:x:p> 1 } }";
        var type = new String[] {"Content-Type", "application/sparql-update"};
        for (var trial : List.of("trial", "trial=true", "tr%69al=true")) {
            assertThat(send("POST", "/" + dataset + "/update?" + trial, text, type).statusCode()).isEqualTo(200);
        }
        assertProblem(send("POST", "/" + dataset + "/update?trial=1", text, type), 400, "invalid");
        var form = "trial=true&update=" + encode(text);
        assertProblem(send("POST", "/" + dataset + "/update", form, "Content-Type", "application/x-www-form-urlencoded"), 400, "invalid");
        assertProblem(send("POST", "/" + dataset + "/version/revert?trial=true", "{\"commit\":\"" + UUID.randomUUID() + "\"}", "Content-Type", "application/json"), 404, "not_found");
        assertThat(head()).isEqualTo(before);
        assertThat(send("POST", "/" + dataset + "/update?trial=false", text, type).statusCode()).isEqualTo(201);
        assertThat(modelIri()).isNull();
    }

    // [utest->dsn~managed-change~3]
    @Test
    void aClientCanSendItsOwnMerge() throws Exception {
        load(full(M1, "a", false).getBytes(StandardCharsets.UTF_8), "application/xml");
        json("/branches", "{\"name\":\"work\"}");
        var work = id(send("POST", "/" + dataset + "/update?branch=work", "INSERT DATA { GRAPH <urn:x:g> { <urn:x:a> <urn:x:p> 1 } }", "Content-Type", "application/sparql-update"));
        var merged = send("POST", "/" + dataset + "/version/commits?merged=" + work, "TX .\nA <urn:x:a> <urn:x:p> \"1\" <cgmes:model:EQ:example.org_north> .\nTC .\n",
                "Content-Type", "text/rdf-patch");
        assertThat(merged.statusCode()).as(merged.body()).isEqualTo(201);
        assertThat(merged.body()).contains(work, "Merge " + work);
        assertThat(modelIri()).isNull();
    }

    // [utest->dsn~error-responses~1]
    @Test
    void theAcceptHeaderDoesNotHideACommit() throws Exception {
        var data = "/" + dataset + G;
        assertThat(send("PUT", data, "<urn:x:a> <urn:x:p> 1 .", "Accept", "text/turtle").statusCode()).isEqualTo(201);
        assertThat(send("POST", "/" + dataset + "/cimxml", full(M1, "a", false), "Content-Type", "application/xml", "Accept", "application/xml").statusCode()).isEqualTo(201);
    }

    // [utest->dsn~error-responses~1]
    @Test
    void rejectsTextThatDoesNotFit() throws Exception {
        assertThat(put(":a :p 1", "SPARQL-VC-Message", "a%20".repeat(2400)).statusCode()).isEqualTo(201);
        assertProblem(put(":a :p 2", "SPARQL-VC-Message", "x".repeat(6000)), 400, "invalid");
        assertProblem(put(":a :p 2", "SPARQL-VC-Message", "a%00b"), 400, "invalid");
        assertProblem(send("PUT", "/" + dataset + "/data?graph=urn:x:" + "g".repeat(900), "<urn:x:a> <urn:x:p> 1 .", "Content-Type", TURTLE), 400, "invalid");
        assertProblem(send("POST", "/" + dataset + "/version/commits", "TX .\nA <urn:x:a> <urn:x:p> \"1\" _:g .\nTC .\n", "Content-Type", "text/rdf-patch"), 400, "invalid");
    }

    private HttpResponse<String> sendSchemas(byte[] body, String type) throws Exception {
        return client.send(request("POST", "/" + dataset + "/schemas", body, "Content-Type", type), HttpResponse.BodyHandlers.ofString());
    }

    private static String schema(String version) throws IOException {
        return Files.readString(Path.of("tests/nmm/resources/schemas/small/test-equipment.rdf")).replace("/1.0", "/" + version);
    }

    // [utest->dsn~schema-graphs~2]
    // [utest->dsn~schema-interface~1]
    @Test
    void aNewDatasetContainsTheSchemasOfTheOperator() throws Exception {
        assertThat(query("ASK { GRAPH <cgmes:schema:EQ> { ?s ?p ?o } }", "")).contains("true");
        assertThat(send("GET", "/" + dataset + "/schemas", null).body())
                .contains("\"name\":\"EQ\"", "\"graph\":\"cgmes:schema:EQ\"", "\"versions\":[\"http://example.org/TestEquipment/1.0\"]", "\"release\":\"1.0.0\"");
        assertThat(sendSchemas(schema("1.0").getBytes(StandardCharsets.UTF_8), "application/rdf+xml").statusCode()).isEqualTo(204);
        update("DROP GRAPH <cgmes:schema:EQ>");
        assertThat(send("GET", "/" + dataset + "/schemas", null).body()).isEqualTo("[]");
        assertProblem(load(full(M1, "a", false).getBytes(StandardCharsets.UTF_8), "application/xml"), 409, "model_conflict");
        assertThat(sendSchemas(schema("1.0").getBytes(StandardCharsets.UTF_8), "application/rdf+xml").statusCode()).isEqualTo(201);
        assertThat(load(full(M1, "a", false).getBytes(StandardCharsets.UTF_8), "application/xml").statusCode()).isEqualTo(201);
        assertProblem(sendSchemas("<a/>".getBytes(StandardCharsets.UTF_8), "application/rdf+xml"), 400, "invalid");
        assertProblem(sendSchemas("no archive".getBytes(StandardCharsets.UTF_8), "application/zip"), 400, "invalid");
    }

    // [utest->dsn~schema-versions~1]
    // [utest->dsn~schemas~2]
    @Test
    void eachVersionOfADatasetHasItsOwnSchemas() throws Exception {
        var old = head();
        var next = sendSchemas(schema("2.0").getBytes(StandardCharsets.UTF_8), "application/rdf+xml");
        assertThat(next.statusCode()).as(next.body()).isEqualTo(201);
        assertThat(send("GET", "/" + dataset + "/schemas", null).body()).contains("TestEquipment/2.0").doesNotContain("TestEquipment/1.0");
        var first = old.replaceAll("(?s).*\"commit\":\"([^\"]*)\".*", "$1");
        assertThat(send("GET", "/" + dataset + "/schemas?commit=" + first, null).body()).contains("TestEquipment/1.0");
        // The model needs the old version.
        assertProblem(load(full(M1, "a", false).getBytes(StandardCharsets.UTF_8), "application/xml"), 409, "model_conflict");
        var model = full(M1, "a", false).replace("TestEquipment/1.0", "TestEquipment/2.0");
        assertThat(load(model.getBytes(StandardCharsets.UTF_8), "application/xml").statusCode()).isEqualTo(201);
        // And now the model stops a change to a version that does not describe it.
        var conflict = sendSchemas(schema("3.0").getBytes(StandardCharsets.UTF_8), "application/rdf+xml");
        assertProblem(conflict, 409, "model_conflict");
        assertThat(conflict.body()).contains("TestEquipment/2.0", "cgmes:model:EQ");
    }

    private static byte[] schemaArchive() throws IOException {
        var out = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(out); var files = Files.walk(Path.of("tests/nmm/resources/schemas/ncp-2.5.0"))) {
            for (var file : files.filter(Files::isRegularFile).toList()) {
                zip.putNextEntry(new ZipEntry("NCP/RDFS/" + file.getFileName()));
                Files.copy(file, zip);
            }
            // The publication of ENTSO-E contains other RDF files also.
            zip.putNextEntry(new ZipEntry("NCP/PROF/RemedialAction-AP-RDFS2020.rdf"));
            zip.write("<rdf:RDF xmlns:rdf='http://www.w3.org/1999/02/22-rdf-syntax-ns#'><rdf:Description rdf:about='urn:x:a' rdf:type='urn:x:Profile'/></rdf:RDF>"
                    .getBytes(StandardCharsets.UTF_8));
        }
        return out.toByteArray();
    }

    // [utest->dsn~schema-interface~1]
    // [utest->dsn~cimxml-reader~5]
    @Test
    void readsTheNetworkCodesAfterTheirSchemasArrive() throws Exception {
        var file = CimXmlTest.dataset(M1, "RA", "a").replace("</rdf:RDF>", """
                <nc:GridStateAlterationRemedialAction xmlns:nc="https://cim4.eu/ns/nc#" rdf:ID="_c1111111-1111-4111-8111-111111111111">
                  <nc:RemedialAction.available>true</nc:RemedialAction.available>
                </nc:GridStateAlterationRemedialAction></rdf:RDF>""").getBytes(StandardCharsets.UTF_8);
        assertProblem(load(file, "application/xml"), 409, "model_conflict");
        var schemas = sendSchemas(schemaArchive(), "application/zip");
        assertThat(schemas.statusCode()).as(schemas.body()).isEqualTo(201);
        assertThat(load(file, "application/xml").statusCode()).isEqualTo(201);
        assertThat(query("SELECT ?a { GRAPH <cgmes:model:RA> { ?r <https://cim4.eu/ns/nc#RemedialAction.available> ?a FILTER (?a = true) } }", "")).isEqualTo("a\ntrue\n");
    }

    // [utest->dsn~logical-graph-names~6]
    // [utest->dsn~context-queries~1]
    @Test
    void allBoundariesTogetherAreOneGraph() throws Exception {
        var south = CimXmlTest.dataset(M2, "BD", "b").replace("example.org/border", "example.org/south").replace("_b1111111", "_b3333333");
        assertThat(load(zip(CimXmlTest.dataset(M1, "BD", "a"), south), "application/zip").statusCode()).isEqualTo(201);
        var names = "SELECT ?n { GRAPH <cgmes:boundary:EQ> { ?b <http://iec.ch/TC57/CIM100#IdentifiedObject.name> ?n } } ORDER BY ?n";
        assertThat(query(names, "")).isEqualTo("n\na\nb\n");
        assertThat(query("SELECT (COUNT(*) AS ?n) { GRAPH <cgmes:boundary-header:EQ> { ?m a <http://www.w3.org/ns/dcat#Dataset> } }", "")).isEqualTo("n\n2\n");
        assertThat(query("SELECT DISTINCT ?g { GRAPH ?g { ?s ?p ?o } FILTER CONTAINS(STR(?g), 'boundary') } ORDER BY ?g", ""))
                .isEqualTo("g\ncgmes:boundary-header:EQ\ncgmes:boundary:EQ\n");
        assertProblem(update("INSERT DATA { GRAPH <cgmes:boundary:EQ> { :x a :Y } }"), 400, "invalid");
        // A deletion changes the correct boundary, and only this boundary gets a new identifier.
        assertThat(update("DELETE WHERE { GRAPH <cgmes:boundary:EQ> { ?b <http://iec.ch/TC57/CIM100#IdentifiedObject.name> 'b' } }").statusCode()).isEqualTo(201);
        assertThat(query(names, "")).isEqualTo("n\na\n");
        assertThat(entries("")).hasSize(2).contains(M1 + ".xml").doesNotContain(M2 + ".xml");
    }

    // [utest->dsn~changes-transfer~3]
    @Test
    void blankNodesKeepTheirIdentityBetweenTheServices() throws Exception {
        var model = full(M1, "a", false).replace("</cim:Breaker>", "<cim:IdentifiedObject.address><cim:StreetAddress><cim:StreetAddress.town>x</cim:StreetAddress.town>"
                + "</cim:StreetAddress></cim:IdentifiedObject.address></cim:Breaker>");
        load(model.getBytes(StandardCharsets.UTF_8), "application/xml");
        var towns = "SELECT ?t { GRAPH <cgmes:model:EQ> { ?a <http://iec.ch/TC57/CIM100#StreetAddress.town> ?t } }";
        assertThat(query(towns, "")).isEqualTo("t\nx\n");
        load(model.replace(M1, M2).replace(">x<", ">y<").getBytes(StandardCharsets.UTF_8), "application/xml");
        assertThat(query(towns, "")).isEqualTo("t\ny\n");
        assertThat(send("GET", "/" + dataset + "/cimxml?graph=" + encode("cgmes:model:EQ"), null).body()).contains(">y<").doesNotContain(">x<");
    }

    // [utest->dsn~health~2]
    @Test
    void tellsItsHealth() throws Exception {
        assertThat(send("GET", "/actuator/health/liveness", null).body()).contains("UP");
        assertThat(send("GET", "/actuator/health/readiness", null).body()).contains("UP");
        assertThat(send("GET", "/actuator/prometheus", null).body()).contains("http_server_requests");
        assertThat(send("GET", "/actuator/env", null).statusCode()).isEqualTo(404);
    }

    // [utest->dsn~response-headers~1]
    @Test
    void theAnswersHaveHeadersThatProtectTheBrowser() throws Exception {
        for (var path : List.of("/", "/datasets", "/" + dataset + "/sparql?query=ASK%7B%7D", "/nothing")) {
            var headers = send("GET", path, null).headers();
            assertThat(headers.firstValue("X-Content-Type-Options")).as(path).contains("nosniff");
            assertThat(headers.firstValue("X-Frame-Options")).as(path).contains("DENY");
            assertThat(headers.firstValue("Content-Security-Policy").orElse("")).as(path).contains("default-src 'none'; script-src 'self';", "frame-ancestors 'none'");
            assertThat(headers.firstValue("Referrer-Policy")).as(path).contains("no-referrer");
            assertThat(headers.firstValue("Cache-Control").orElse("")).as(path).contains("no-");
        }
    }

    // [utest->dsn~response-headers~1]
    @Test
    void theHeaderAndThePageHaveTheSameRules() throws Exception {
        var page = Files.readString(Path.of("src/ui/index.html"));
        var rules = page.substring(page.indexOf("default-src"), page.indexOf('"', page.indexOf("default-src")));
        assertThat(send("GET", "/datasets", null).headers().firstValue("Content-Security-Policy")).contains(rules + "; frame-ancestors 'none'");
    }

    // [utest->dsn~managed-change~3]
    @Test
    void changesAtTheSameTimeAreNotLost() throws Exception {
        load(full(M1, "a", false).getBytes(StandardCharsets.UTF_8), "application/xml");
        try (var threads = Executors.newVirtualThreadPerTaskExecutor()) {
            var results = new ArrayList<Future<HttpResponse<String>>>();
            for (int i = 0; i < 40; i++) {
                var text = "INSERT DATA { GRAPH <cgmes:model:EQ> { :x :p " + i + " } }";
                results.add(threads.submit(() -> update(text)));
            }
            for (var result : results) {
                assertThat(result.get().statusCode()).as(result.get().body()).isEqualTo(201);
            }
        }
        assertThat(query("SELECT (COUNT(*) AS ?n) { GRAPH <cgmes:model:EQ> { :x :p ?o } }", "")).isEqualTo("n\n40\n");
    }
}
