package io.github.arnebdt.cimnemom.nmm;

import eu.neverblink.jelly.convert.jena.riot.JellyLanguage;
import eu.neverblink.jelly.convert.jena.sparql.JellySparqlLanguage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.apache.jena.graph.Graph;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.riot.RDFWriter;
import org.apache.jena.riot.rowset.RowSetReaderRegistry;
import org.apache.jena.sparql.core.DatasetGraphFactory;
import org.apache.jena.sparql.exec.RowSet;
import org.apache.jena.sparql.graph.GraphFactory;
import org.apache.jena.sparql.util.Context;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;

/** The binary format Jelly: results of queries, and models without XML. */
@SpringBootTest(classes = NmmApplication.class, properties = {"spring.config.name=nmm",
        "nmm.schemas-directory=tests/nmm/resources/schemas/cgmes-3.0"}, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class JellyTest extends GridTestBase {

    private static final String RESULTS = JellySparqlLanguage.JELLY_SPARQL.getHeaderString();
    private static final String TRIPLES = JellyLanguage.JELLY.getHeaderString();

    private HttpResponse<byte[]> ask(String query, String accept) throws Exception {
        return client.send(request("POST", "/" + dataset + "/sparql?" + mas(NORTH).substring(1), query.getBytes(StandardCharsets.UTF_8),
                "Content-Type", "application/sparql-query", "Accept", accept), HttpResponse.BodyHandlers.ofByteArray());
    }

    private static byte[] jelly(String turtle) {
        var graph = GraphFactory.createDefaultGraph();
        RDFParser.fromString("PREFIX cim: <http://iec.ch/TC57/CIM100#> PREFIX md: <http://iec.ch/TC57/61970-552/ModelDescription/1#> " + turtle, Lang.TURTLE).parse(graph);
        return jelly(graph);
    }

    private static byte[] jelly(Graph graph) {
        var out = new ByteArrayOutputStream();
        RDFWriter.source(graph).lang(JellyLanguage.JELLY).output(out);
        return out.toByteArray();
    }

    // [utest->dsn~jelly-results~1]
    @Test
    void aQueryCanHaveAResultInJelly() throws Exception {
        loadNorth();
        var response = ask("SELECT ?n ?none { GRAPH <cgmes:model:EQ> { ?s <http://iec.ch/TC57/CIM100#IdentifiedObject.name> ?n } } ORDER BY ?n", RESULTS + ", application/sparql-results+json;q=0.5");
        assertThat(response.headers().firstValue("Content-Type")).hasValue(RESULTS);
        RowSet rows = RowSetReaderRegistry.getFactory(JellySparqlLanguage.JELLY_SPARQL).create(JellySparqlLanguage.JELLY_SPARQL)
                .read(new ByteArrayInputStream(response.body()), new Context());
        assertThat(rows.getResultVars()).extracting(Object::toString).containsExactly("?n", "?none");
        assertThat(rows.next().get("n").getLiteralLexicalForm()).isEqualTo("eq");
        assertThat(rows.hasNext()).isFalse();
        // A client that accepts everything still gets JSON.
        assertThat(ask("ASK {}", "*/*").headers().firstValue("Content-Type").orElseThrow()).startsWith("application/sparql-results+json");

        var graph = GraphFactory.createDefaultGraph();
        RDFParser.source(new ByteArrayInputStream(ask("CONSTRUCT { ?s ?p ?o } { GRAPH <cgmes:model:EQ> { ?s ?p ?o } }", TRIPLES).body())).lang(JellyLanguage.JELLY).parse(graph);
        assertThat(graph.size()).isGreaterThan(1);
    }

    private HttpResponse<String> importJelly(byte[] body) throws Exception {
        return load(body, TRIPLES);
    }

    private static final String HEADER = """
            <urn:uuid:%s> a md:FullModel ; md:Model.profile "http://iec.ch/TC57/ns/CIM/StateVariables-EU/3.0" ; md:Model.modelingAuthoritySet "http://example.org/north" ;
              md:Model.scenarioTime "2026-01-01T00:30:00Z" ; md:Model.created "2026-01-01T00:00:00Z" ; md:Model.version "7" ; md:Model.DependentOn <urn:uuid:%s> .
            <urn:uuid:aaaaaaaa-0000-4000-8000-000000000009> a cim:SvVoltage ; cim:SvVoltage.v "400.5" ; cim:SvVoltage.angle "1.5"^^<http://www.w3.org/2001/XMLSchema#float> .
            """;

    // [utest->dsn~jelly-import~2]
    @Test
    void aModelCanBeAListOfTriples() throws Exception {
        loadNorth();
        var response = importJelly(jelly(HEADER.formatted(id('7'), TP)));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        // The schemas supply the datatypes, the same as for CIMXML.
        assertThat(query("SELECT ?v (DATATYPE(?v) AS ?t) { GRAPH <cgmes:model:SV> { ?s <http://iec.ch/TC57/CIM100#SvVoltage.v> ?v } }", mas(NORTH) + "&scenarioTime=" + T1))
                .contains("400.5,http://www.w3.org/2001/XMLSchema#float");
        assertThat(versions(context("scenarioTime=" + T1 + "&mas=" + encode(NORTH)).get("models"))).contains("SV 7");
        assertThat(send("GET", "/" + dataset + "/cimxml/log", null).body()).contains(id('7'));
        // The same model again is no change.
        assertThat(importJelly(jelly(HEADER.formatted(id('7'), TP))).statusCode()).isEqualTo(204);
    }

    // [utest->dsn~jelly-import~2]
    @Test
    void anArchiveCanContainManyResults() throws Exception {
        loadNorth();
        var out = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(out)) {
            for (var number : new char[] {'7', '8'}) {
                zip.putNextEntry(new ZipEntry(number + ".JELLY"));
                zip.write(jelly(HEADER.formatted(id(number), TP).replace("T00:30", number == '7' ? "T00:30" : "T01:30")));
            }
        }
        var response = load(out.toByteArray(), "application/zip");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        // One commit contains all of them.
        for (var time : new String[] {T1, T2}) {
            assertThat(query("SELECT ?v { GRAPH <cgmes:model:SV> { ?s <http://iec.ch/TC57/CIM100#SvVoltage.v> ?v } }", mas(NORTH) + "&scenarioTime=" + time)).contains("400.5");
        }
    }

    /** A program reads the context as files, calculates, and sends the result. No exchanged model is necessary. */
    // [utest->dsn~file-view~1]
    // [utest->dsn~working-data-links~1]
    @Test
    void aCalculationUsesTheWorkingDataAndSendsItsResult() throws Exception {
        loadNorth();
        update("INSERT DATA { GRAPH <cgmes:model:SSH:example.org_north:20260101T003000Z> { <urn:uuid:aaaaaaaa-0000-4000-8000-000000000077> a <http://iec.ch/TC57/CIM100#Terminal> } }");
        var select = "scenarioTime=" + T1 + "&mas=" + encode(NORTH);
        var graphs = "SELECT ?g ?m (COUNT(*) AS ?n) { GRAPH ?g { ?m a <http://iec.ch/TC57/61970-552/ModelDescription/1#FullModel> . ?s ?p ?o } } GROUP BY ?g ?m ORDER BY ?g";
        var rows = query(graphs, "&view=files&" + select);
        // One graph for each model. The SSH changed, thus its header contains the working data and its commit.
        assertThat(rows).contains("cgmes:file:EQ:example.org_north:20260101T003000Z,", "cgmes:file:SSH:example.org_north:20260101T003000Z,cgmes:model:SSH:example.org_north:20260101T003000Z#")
                .doesNotContain("cgmes:header", "schema");
        // The default graph is the union of the models.
        assertThat(query("ASK { ?m a <http://iec.ch/TC57/61970-552/ModelDescription/1#FullModel> . ?t a <http://iec.ch/TC57/CIM100#Terminal> }", "&view=files&" + select)).contains("true");
        assertProblem(send("GET", "/" + dataset + "/sparql?view=other&query=" + encode("ASK {}"), null), 400, "invalid");

        var ssh = working(context(select), "SSH");
        var tp = working(context(select), "EQ");
        var response = importJelly(jelly(HEADER.formatted(id('8'), "XX").replace("urn:uuid:XX", tp).replace("DependentOn", "DependentOn <" + ssh + "> ; md:Model.DependentOn")));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        var item = item(context(select), "SV");
        assertThat(item.get("edited").asBoolean()).isTrue();
        assertThat(item.get("outdated").asBoolean()).isFalse();
        assertThat(item.get("uses").toString()).contains(ssh.split("#")[1]);
        // The identifier is not an exchanged model.
        assertThat(send("GET", "/" + dataset + "/models", null).body()).doesNotContain(id('8'));

        // The SSH uses the EQ. Thus the commit of the EQ is an exact dependency below the SSH.
        assertThat(query("SELECT ?p ?d { GRAPH <cgmes:model-info:SV:example.org_north:20260101T003000Z> { ?s ?p ?d } FILTER(STRSTARTS(STR(?p), STR(<https://arne-bdt.github.io/cimnemom/vocabulary#uses>))) }", ""))
                .contains("#uses," + ssh, "#usesIndirectly," + tp);
        // A newer SSH makes the result old. The context does not contain it any more.
        update("DELETE DATA { GRAPH <cgmes:model:SSH:example.org_north:20260101T003000Z> { <urn:uuid:aaaaaaaa-0000-4000-8000-000000000077> a <http://iec.ch/TC57/CIM100#Terminal> } }");
        assertThat(context(select).get("leftOut").toString()).contains("cgmes:model:SV");
        assertProblem(importJelly(jelly(HEADER.formatted(id('9'), "XX").replace("urn:uuid:XX", ssh.split("#")[0] + "#" + UUID.randomUUID()))), 409, "model_conflict");
    }

    private static JsonNode item(JsonNode report, String profile) {
        for (var item : report.get("models")) {
            if (item.get("graph").asString().equals("cgmes:model:" + profile)) {
                return item;
            }
        }
        throw new AssertionError("no " + profile + " in " + report);
    }

    private static String working(JsonNode report, String profile) {
        return item(report, profile).get("data").asString() + "#" + item(report, profile).get("revision").asString();
    }

    // [utest->dsn~jelly-import~2]
    @Test
    void anIncorrectListIsAnError() throws Exception {
        assertProblem(importJelly(jelly("<urn:uuid:1> a cim:SvVoltage .")), 400, "invalid");
        assertProblem(importJelly("no jelly".getBytes(StandardCharsets.UTF_8)), 400, "invalid");
        var quads = new ByteArrayOutputStream();
        var data = DatasetGraphFactory.create();
        RDFParser.fromString("<urn:g> { <urn:s> <urn:p> 1 }", Lang.TRIG).parse(data);
        RDFWriter.source(data).lang(JellyLanguage.JELLY).output(quads);
        assertProblem(importJelly(quads.toByteArray()), 400, "invalid");
    }
}
