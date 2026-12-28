package io.github.arnebdt.cimnemom.nmm;

import eu.neverblink.jelly.convert.jena.riot.JellyLanguage;
import java.io.ByteArrayInputStream;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipInputStream;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.DatasetGraphFactory;
import org.apache.jena.sparql.util.IsoMatcher;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** Exports of a view for other databases, and of a complete scenario. */
@SpringBootTest(classes = NmmApplication.class, properties = {"spring.config.name=nmm",
        "nmm.schemas-directory=tests/nmm/resources/schemas/cgmes-3.0"}, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ExportTest extends GridTestBase {

    private static final String T3 = "2026-01-01T02:30:00Z";
    private static final String SSH3 = id('5');
    private static final String DAY = "\"start\":\"2026-01-01T00:00:00Z\",\"end\":\"2026-01-02T00:00:00Z\"";

    private HttpResponse<byte[]> bytes(String path) throws Exception {
        return client.send(request("GET", "/" + dataset + path, new byte[0]), HttpResponse.BodyHandlers.ofByteArray());
    }

    // The view

    private DatasetGraph view(String format, String parameters) throws Exception {
        var response = bytes("/context/data?format=" + format + parameters);
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Encoding")).isEmpty();
        assertThat(response.headers().firstValue("Content-Disposition")).contains("attachment; filename=\"" + dataset + "." + format + ".gz\"");
        var data = DatasetGraphFactory.create();
        RDFParser.source(new GZIPInputStream(new ByteArrayInputStream(response.body()))).base("http://example.org/base/")
                .lang(format.equals("jelly") ? JellyLanguage.JELLY : Lang.JSONLD).parse(data);
        return data;
    }

    // [utest->dsn~view-export~2]
    @Test
    void aViewBecomesAFileForOtherDatabases() throws Exception {
        loadNorth();
        load(model(SSH2, "SteadyStateHypothesis", SOUTH, T1, 1, "south"));
        var special = "GRAPH <cgmes:model:SSH> { <urn:x> a <urn:T>, <urn:U> ; <urn:p> 1.50, 'a \"text\"\\n\u00e4', 'Netz'@de, true, [ a <urn:B> ; <urn:p> [ <urn:q> 1 ] ], '' }";
        assertThat(send("POST", "/" + dataset + "/update?" + mas(SOUTH).substring(1), "INSERT DATA { " + special + " }", "Content-Type", "application/sparql-update")
                .statusCode()).isEqualTo(201);

        var jelly = view("jelly", "");
        var all = send("GET", "/" + dataset + "/sparql?scenarioTime=" + T1 + "&query=" + encode("CONSTRUCT { GRAPH ?g { ?s ?p ?o } } { GRAPH ?g { ?s ?p ?o } }"),
                null, "Accept", "application/n-quads");
        assertThat(all.statusCode()).as(all.body()).isEqualTo(200);
        var expected = DatasetGraphFactory.create();
        RDFParser.fromString(all.body(), Lang.NQUADS).parse(expected);
        // The database also contains the schemas and settings. They are not a part of the view.
        var names = List.of("cgmes:model:EQ", "cgmes:model:SSH", "cgmes:model:TP", "cgmes:model:SV", "cgmes:boundary:EQ", "cgmes:header:SSH", "cgmes:boundary-header:EQ", "cgmes:context");
        for (var name : names) {
            var graph = NodeFactory.createURI(name);
            assertThat(jelly.getGraph(graph).isEmpty()).as(name).isFalse();
            assertThat(jelly.getGraph(graph).isIsomorphicWith(expected.getGraph(graph))).as(name).isTrue();
        }
        assertThat(jelly.stream().map(quad -> quad.getGraph().getURI()).collect(Collectors.toSet())).containsAll(names).noneMatch(name -> name.startsWith("cgmes:schema"));
        assertThat(IsoMatcher.isomorphic(jelly, view("jsonld", ""))).isTrue();

        assertThat(view("jsonld", mas(SOUTH)).toString()).contains("south").doesNotContain("ssh 1");
        assertProblem(send("GET", "/" + dataset + "/context/data?format=xml", null), 400, "invalid");
        assertProblem(send("GET", "/" + dataset + "/context/data?format=jelly&mas=nobody", null), 404, "not_found");
        // A view of an export does not make a new version of a model.
        assertThat(send("GET", "/" + dataset + "/cimxml/log", null).body()).doesNotContain("EXPORT");
    }

    // The scenario

    private void scenario() throws Exception {
        loadNorth();
        load(model(SSH2, "SteadyStateHypothesis", NORTH, T2, 1, "ssh hour 2", EQ), model(SSH3, "SteadyStateHypothesis", NORTH, T3, 1, "ssh hour 3", EQ));
        assertThat(send("PUT", "/" + dataset + "/time-resolutions", "{\"profiles\":{\"EQ\":\"global\",\"SSH\":\"hourly\",\"SV\":\"hourly\",\"TP\":\"hourly\"}}",
                "Content-Type", "application/json").statusCode()).isEqualTo(201);
        var name = "scenario-" + UUID.randomUUID();
        var created = send("POST", "/" + dataset + "/scenarios", "{\"name\":\"" + name + "\"," + DAY + "}", "Content-Type", "application/json");
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        dataset = name;
    }

    private HttpResponse<byte[]> archive(String parameters) throws Exception {
        var response = bytes("/scenario/cimxml" + parameters);
        assertThat(response.statusCode()).as(new String(response.body(), StandardCharsets.UTF_8)).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Disposition")).contains("attachment; filename=\"" + dataset + ".cimxml.zip\"");
        return response;
    }

    private static Map<String, String> files(HttpResponse<byte[]> archive) throws Exception {
        var files = new LinkedHashMap<String, String>();
        try (var zip = new ZipInputStream(new ByteArrayInputStream(archive.body()))) {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                var text = new String(zip.readAllBytes(), StandardCharsets.UTF_8);
                files.put(text.replaceAll("(?s)^.*?Model rdf:about=\"urn:uuid:([^\"]*).*$", "$1"), text);
            }
        }
        return files;
    }

    private String hour(String time) throws Exception {
        return select("SSH", "&scenarioTime=" + time + mas(NORTH)).body();
    }

    private void loadIntoNewDataset(byte[] archive) throws Exception {
        dataset = "copy-" + UUID.randomUUID();
        assertThat(send("PUT", "/datasets/" + dataset, "").statusCode()).isEqualTo(201);
        var loaded = load(archive, "application/zip");
        assertThat(loaded.statusCode()).as(loaded.body()).isEqualTo(201);
        assertThat(hour(T1)).contains("ssh 1");
        assertThat(hour(T2)).contains("ssh hour 2").doesNotContain("ssh 1");
        assertThat(hour(T3)).contains("ssh hour 3").doesNotContain("ssh hour 2");
    }

    // [utest->dsn~scenario-export~2]
    @Test
    void aScenarioBecomesAnArchiveOfFullModels() throws Exception {
        assertProblem(send("GET", "/" + dataset + "/scenario/cimxml", null), 404, "not_found");
        scenario();
        var archive = archive("");
        assertThat(archive.headers().firstValue("Cimnemom-Left-Out")).contains("0");
        var files = files(archive);
        // Nothing changed, thus the models keep their identifiers.
        assertThat(files.keySet()).containsExactlyInAnyOrder(EQ, id('b'), SSH1, SSH2, SSH3, TP, SV);
        assertThat(files.values()).allMatch(file -> file.contains("md:FullModel"));
        assertThat(send("GET", "/" + dataset + "/cimxml/log", null).body()).contains("EXPORT", SSH3);
        loadIntoNewDataset(archive.body());
    }

    // [utest->dsn~scenario-export~2]
    @Test
    void theHoursOfAScenarioBecomeDifferenceModels() throws Exception {
        scenario();
        var archive = archive("?difference=true");
        var files = files(archive);
        assertThat(files).hasSize(7).containsKeys(EQ, id('b'), SSH1, TP, SV).doesNotContainKeys(SSH2, SSH3);
        assertThat(files.values().stream().filter(file -> file.contains("dm:DifferenceModel"))).hasSize(2);
        assertThat(files.get(SSH1)).contains("md:FullModel");
        var second = files.entrySet().stream().filter(file -> file.getValue().contains(">ssh hour 2<") && file.getValue().contains(">ssh 1<")).findFirst().orElseThrow();
        assertThat(second.getValue()).contains("Supersedes rdf:resource=\"urn:uuid:" + SSH1, T2);
        var third = files.values().stream().filter(file -> file.contains(">ssh hour 3<") && file.contains(">ssh hour 2<")).findFirst().orElseThrow();
        assertThat(third).contains("Supersedes rdf:resource=\"urn:uuid:" + second.getKey(), T3);

        // The same request gives the same models, and the usual export keeps the old identifiers.
        assertThat(files(archive("?difference=true"))).isEqualTo(files);
        assertThat(files(archive("")).keySet()).contains(SSH2, SSH3);
        assertThat(send("GET", "/" + dataset + "/cimxml?graph=cgmes:model:SSH&scenarioTime=" + T2 + mas(NORTH), null).body()).contains("FullModel rdf:about=\"urn:uuid:" + SSH2);
        loadIntoNewDataset(archive.body());
        // An export of the copy also keeps the identifiers of the difference models.
        assertThat(send("GET", "/" + dataset + "/cimxml?graph=cgmes:model:SSH&scenarioTime=" + T2 + mas(NORTH), null).body()).contains("urn:uuid:" + second.getKey());
    }

    // [utest->dsn~scenario-export~2]
    @Test
    void aBlankNodeNeedsAFullModel() throws Exception {
        scenario();
        var insert = "INSERT { GRAPH <cgmes:model:SSH> { ?s <http://iec.ch/TC57/CIM100#Location.mainAddress> [ a <http://iec.ch/TC57/CIM100#StreetAddress> ] } } "
                + "WHERE { GRAPH <cgmes:model:SSH> { ?s <http://iec.ch/TC57/CIM100#IdentifiedObject.name> ?n } }";
        var changed = send("POST", "/" + dataset + "/update?scenarioTime=" + T2 + mas(NORTH), insert, "Content-Type", "application/sparql-update");
        assertThat(changed.statusCode()).as(changed.body()).isEqualTo(201);
        var files = files(archive("?difference=true"));
        assertThat(files.values()).noneMatch(file -> file.contains("dm:DifferenceModel"));
        loadIntoNewDataset(archive("?difference=true").body());
    }

    // [utest->dsn~period-export~1]
    // [utest->dsn~export-file-names~1]
    @Test
    void anExportContainsAllTimesOfAPeriod() throws Exception {
        loadNorth();
        load(model(SSH2, "SteadyStateHypothesis", NORTH, T2, 1, "ssh hour 2", EQ), model(SSH3, "SteadyStateHypothesis", NORTH, T3, 1, "ssh hour 3", EQ));
        assertThat(send("PUT", "/" + dataset + "/time-resolutions", "{\"profiles\":{\"EQ\":\"global\",\"SSH\":\"hourly\",\"SV\":\"hourly\",\"TP\":\"hourly\"}}",
                "Content-Type", "application/json").statusCode()).isEqualTo(201);
        var period = bytes("/cimxml?scenarioTime=" + T1 + "&until=" + T2 + mas(NORTH));
        assertThat(period.statusCode()).as(new String(period.body(), StandardCharsets.UTF_8)).isEqualTo(200);
        // A model that belongs to more than one time is in the archive one time only.
        assertThat(files(period).keySet()).contains(EQ, SSH1, SSH2, TP, SV).doesNotContain(SSH3);
        var names = new ArrayList<String>();
        try (var zip = new ZipInputStream(new ByteArrayInputStream(period.body()))) {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                names.add(entry.getName());
            }
        }
        assertThat(names).doesNotHaveDuplicates().allMatch(name -> name.matches("(\\d{8}T\\d{6}Z_)?[A-Za-z0-9.-]+(_[A-Za-z0-9.-]+)*_(EQ|SSH|TP|SV)_(boundary_)?001\\.xml"));
        assertProblem(send("GET", "/" + dataset + "/cimxml?until=" + T2, null), 400, "invalid");
        assertProblem(send("GET", "/" + dataset + "/cimxml?scenarioTime=" + T2 + "&until=" + T1, null), 400, "invalid");
        assertProblem(send("GET", "/" + dataset + "/cimxml?scenarioTime=" + T1 + "&until=" + T2 + "&graph=cgmes:model:EQ", null), 400, "invalid");
    }

    private HttpResponse<String> copy(String from, String to) throws Exception {
        return send("POST", "/" + dataset + "/context/copy?branch=future&scenarioTime=" + from + mas(NORTH), "{\"scenarioTime\":\"" + to + "\"}", "Content-Type", "application/json");
    }

    private java.util.Set<String> profiles(String time) throws Exception {
        var report = send("GET", "/" + dataset + "/context?branch=future&scenarioTime=" + time + mas(NORTH), null);
        assertThat(report.statusCode()).as(report.body()).isEqualTo(200);
        return JsonMapper.shared().readTree(report.body()).get("models").valueStream().filter(item -> item.get("data").asString().startsWith("cgmes:model:"))
                .map(item -> item.get("profile").asString()).collect(java.util.stream.Collectors.toSet());
    }

    // [utest->dsn~time-copy~3]
    @Test
    void theInputsGetADifferentScenarioTime() throws Exception {
        loadNorth();
        var next = "2033-01-01T00:30:00Z";
        assertThat(send("POST", "/" + dataset + "/version/branches", "{\"name\":\"future\",\"from\":\"main\"}", "Content-Type", "application/json").statusCode()).isEqualTo(201);
        var copy = copy(T1, next);
        assertThat(copy.statusCode()).as(copy.body()).isEqualTo(201);
        // A calculation makes the results again.
        assertThat(profiles(next)).containsExactlyInAnyOrder("EQ", "SSH");
        assertThat(profiles(T1)).contains("TP", "SV");
        var files = files(bytes("/cimxml?branch=future&scenarioTime=" + next + mas(NORTH)));
        assertThat(files.keySet()).doesNotContain(EQ, SSH1);
        var eq = files.entrySet().stream().filter(file -> file.getValue().contains("CoreEquipment") || file.getValue().contains("/Equipment")).filter(file -> file.getValue().contains(next)).findFirst().orElseThrow();
        // The new SSH needs the new EQ, and not the old one.
        assertThat(files.values()).anyMatch(file -> file.contains("SteadyState") && file.contains(next) && file.contains("DependentOn rdf:resource=\"urn:uuid:" + eq.getKey()) && file.contains("ssh 1"));
        assertProblem(copy(T1, next), 409, "exists");
        assertProblem(copy(T1, T1), 409, "exists");
        assertProblem(copy(T1, "tomorrow"), 400, "invalid");
        assertProblem(send("POST", "/" + dataset + "/context/copy?commit=" + UUID.randomUUID(), "{\"scenarioTime\":\"" + next + "\"}", "Content-Type", "application/json"), 400, "invalid");
        // An EQ for all times needs no copy.
        assertThat(send("PUT", "/" + dataset + "/time-resolutions?branch=future", "{\"profiles\":{\"EQ\":\"global\"}}", "Content-Type", "application/json").statusCode()).isIn(200, 201);
        var later = copy(T1, "2034-01-01T00:30:00Z");
        assertThat(later.statusCode()).as(later.body()).isEqualTo(201);
        assertThat(later.body()).contains("2034-01-01T00:30:00Z: SSH\"");
        assertThat(profiles("2034-01-01T00:30:00Z")).containsExactlyInAnyOrder("EQ", "SSH");
    }

    // [utest->dsn~scenario-export~2]
    @Test
    void oldResultsAreNotInTheArchive() throws Exception {
        scenario();
        var update = "DELETE { GRAPH <cgmes:model:SSH> { ?s ?p 'ssh 1' } } INSERT { GRAPH <cgmes:model:SSH> { ?s ?p 'new' } } WHERE { GRAPH <cgmes:model:SSH> { ?s ?p 'ssh 1' } }";
        assertThat(send("POST", "/" + dataset + "/update?scenarioTime=" + T1 + mas(NORTH), update, "Content-Type", "application/sparql-update").statusCode()).isEqualTo(201);
        var archive = archive("");
        assertThat(files(archive).values()).hasSize(5).noneMatch(file -> file.contains(">sv<") || file.contains(">ssh 1<"));
        assertThat(archive.headers().firstValue("Cimnemom-Left-Out")).contains("2");
        var log = JsonMapper.shared().readTree(send("GET", "/" + dataset + "/cimxml/log", null).body());
        assertThat(log.get(0).get("detail").asString()).contains("does not contain 2 models");
    }

    // [utest->dsn~time-copy~3]
    // [utest->dsn~model-export~4]
    // [utest->dsn~view-export~2]
    @Test
    void aContextWithoutGridDataGivesNoFileAndNoCopy() throws Exception {
        for (var path : List.of("/cimxml", "/context/data?format=jelly")) {
            var empty = send("GET", "/" + dataset + path, null);
            assertProblem(empty, 404, "not_found");
            assertThat(empty.headers().firstValue("Content-Disposition")).isEmpty();
        }
        load(model(id('b'), "EquipmentBoundary", "http://example.org/border", T1, 1, "border"));
        assertProblem(send("POST", "/" + dataset + "/context/copy?scenarioTime=" + T1, "{\"scenarioTime\":\"" + T2 + "\"}", "Content-Type", "application/json"), 404, "not_found");
    }
}
