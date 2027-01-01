package io.github.arnebdt.cimnemom.nmm;

import eu.neverblink.jelly.convert.jena.riot.JellyLanguage;
import java.io.ByteArrayInputStream;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.DatasetGraphFactory;
import org.apache.jena.sparql.util.IsoMatcher;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** Exports of a view for other databases, and of a complete study. */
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

    // The study

    private void study() throws Exception {
        loadNorth();
        load(model(SSH2, "SteadyStateHypothesis", NORTH, T2, 1, "ssh hour 2", EQ), model(SSH3, "SteadyStateHypothesis", NORTH, T3, 1, "ssh hour 3", EQ));
        makeStudy();
    }

    private HttpResponse<byte[]> archive(String parameters) throws Exception {
        var response = bytes("/study/cimxml" + parameters);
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
        assertThat(send("PUT", "/datasets/" + dataset + "?type=STUDY", "").statusCode()).isEqualTo(201);
        var loaded = load(archive, "application/zip");
        assertThat(loaded.statusCode()).as(loaded.body()).isEqualTo(201);
        assertThat(hour(T1)).contains("ssh 1");
        assertThat(hour(T2)).contains("ssh hour 2").doesNotContain("ssh 1");
        assertThat(hour(T3)).contains("ssh hour 3").doesNotContain("ssh hour 2");
    }

    // [utest->dsn~study-export~3]
    @Test
    void aStudyBecomesAnArchiveOfFullModels() throws Exception {
        assertProblem(send("GET", "/" + dataset + "/study/cimxml", null), 404, "not_found");
        study();
        var archive = archive("");
        assertThat(archive.headers().firstValue("Cimnemom-Left-Out")).contains("0");
        var files = files(archive);
        // Nothing changed, thus the models keep their identifiers.
        assertThat(files.keySet()).containsExactlyInAnyOrder(EQ, id('b'), SSH1, SSH2, SSH3, TP, SV);
        assertThat(files.values()).allMatch(file -> file.contains("md:FullModel"));
        assertThat(send("GET", "/" + dataset + "/cimxml/log", null).body()).contains("EXPORT", SSH3);
        loadIntoNewDataset(archive.body());
    }

    /** Several threads make the files. */
    // [utest->dsn~parallel-export~1]
    @Test
    void theArchiveHasAFixedSequenceAndCompleteFiles() throws Exception {
        loadNorth();
        var hours = new ArrayList<String>();
        for (int hour = 1; hour < 24; hour++) {
            hours.add(model(UUID.randomUUID().toString(), "SteadyStateHypothesis", NORTH, "2026-01-01T%02d:30:00Z".formatted(hour), 1, "ssh hour " + hour, EQ));
        }
        load(hours.toArray(String[]::new));
        assertThat(send("PUT", "/" + dataset + "/time-resolutions", "{\"profiles\":{\"EQ\":\"daily\",\"SSH\":\"hourly\",\"SV\":\"hourly\",\"TP\":\"hourly\"}}",
                "Content-Type", "application/json").statusCode()).isEqualTo(201);
        var archive = bytes("/cimxml?scenarioTime=" + T1 + "&until=2026-01-01T23:30:00Z" + mas(NORTH));
        assertThat(archive.statusCode()).isEqualTo(200);
        var files = files(archive);
        // The log contains the models in the sequence of the export.
        var log = JsonMapper.shared().readTree(send("GET", "/" + dataset + "/cimxml/log", null).body()).get(0);
        assertThat(log.get("models").valueStream().map(model -> model.asString().replace("urn:uuid:", "")).toList()).hasSize(28).isEqualTo(List.copyOf(files.keySet()));
        // Each file is the same as the document of the export with one model.
        for (int hour = 0; hour < 24; hour++) {
            var document = send("GET", "/" + dataset + "/cimxml?graph=cgmes:model:SSH&scenarioTime=2026-01-01T%02d:30:00Z".formatted(hour) + mas(NORTH), null);
            assertThat(document.statusCode()).as(document.body()).isEqualTo(200);
            assertThat(files).containsValue(document.body());
        }
        // The directory at the end agrees with the files. A program such as a file manager reads only the directory.
        var file = Files.createTempFile("export", ".zip");
        try {
            Files.write(file, archive.body());
            try (var zip = new ZipFile(file.toFile())) {
                var fromDirectory = new ArrayList<String>();
                for (var entry : zip.stream().toList()) {
                    fromDirectory.add(new String(zip.getInputStream(entry).readAllBytes(), StandardCharsets.UTF_8));
                }
                assertThat(fromDirectory).isEqualTo(List.copyOf(files.values()));
            }
        } finally {
            Files.delete(file);
        }
    }

    // [utest->dsn~parallel-export~1]
    @Test
    void anErrorInOneFileGivesNoArchive() throws Exception {
        study();
        var insert = "INSERT { GRAPH <cgmes:model:SSH> { ?s <http://iec.ch/TC57/CIM100#IdentifiedObject.description> 'Netz'@de } } "
                + "WHERE { GRAPH <cgmes:model:SSH> { ?s <http://iec.ch/TC57/CIM100#IdentifiedObject.name> ?n } }";
        var changed = send("POST", "/" + dataset + "/update?scenarioTime=" + T3 + mas(NORTH), insert, "Content-Type", "application/sparql-update");
        assertThat(changed.statusCode()).as(changed.body()).isEqualTo(201);
        for (var parameters : List.of("", "?difference=true")) {
            var response = send("GET", "/" + dataset + "/study/cimxml" + parameters, null);
            assertProblem(response, 400, "invalid");
            assertThat(response.body()).contains("language tags");
            assertThat(response.headers().firstValue("Content-Disposition")).isEmpty();
        }
        assertThat(send("GET", "/" + dataset + "/cimxml/log", null).body()).contains("FAILED");
    }

    // [utest->dsn~study-export~3]
    @Test
    void theHoursOfAStudyBecomeDifferenceModels() throws Exception {
        study();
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

    // [utest->dsn~study-export~3]
    @Test
    void aBlankNodeNeedsAFullModel() throws Exception {
        study();
        var insert = "INSERT { GRAPH <cgmes:model:SSH> { ?s <http://iec.ch/TC57/CIM100#Location.mainAddress> [ a <http://iec.ch/TC57/CIM100#StreetAddress> ] } } "
                + "WHERE { GRAPH <cgmes:model:SSH> { ?s <http://iec.ch/TC57/CIM100#IdentifiedObject.name> ?n } }";
        var changed = send("POST", "/" + dataset + "/update?scenarioTime=" + T2 + mas(NORTH), insert, "Content-Type", "application/sparql-update");
        assertThat(changed.statusCode()).as(changed.body()).isEqualTo(201);
        var files = files(archive("?difference=true"));
        assertThat(files.values()).noneMatch(file -> file.contains("dm:DifferenceModel"));
        // Only the second time has the blank node. Thus the third time is still a difference from the first one.
        files = files(archive(FIRST));
        assertThat(files.values().stream().filter(file -> file.contains("dm:DifferenceModel"))).hasSize(1);
        fileWith(files, "dm:DifferenceModel", ">ssh hour 3<", ">ssh 1<", supersedes(SSH1));
        assertSameAfterImport("SSH:example.org_north:20260101T003000Z", "SSH:example.org_north:20260101T013000Z", "SSH:example.org_north:20260101T023000Z");
    }

    private static final String CHAIN = "?difference=true";
    private static final String FIRST = "?difference=true&from=first";

    private static String fileWith(Map<String, String> files, String... parts) {
        var found = files.entrySet().stream().filter(file -> List.of(parts).stream().allMatch(file.getValue()::contains)).map(Map.Entry::getKey).toList();
        assertThat(found).as(String.join(", ", parts)).hasSize(1);
        return found.getFirst();
    }

    private static String supersedes(String id) {
        return "Supersedes rdf:resource=\"urn:uuid:" + id + "\"";
    }

    /** The content of each stored graph of the study. */
    private Map<String, Graph> content(String... keys) throws Exception {
        var result = new LinkedHashMap<String, Graph>();
        for (var key : keys) {
            var response = send("GET", "/" + dataset + "/data?graph=" + encode("cgmes:model:" + key), null, "Accept", "application/n-triples");
            assertThat(response.statusCode()).as(key + response.body()).isEqualTo(200);
            result.put(key, RDFParser.fromString(response.body(), Lang.NTRIPLES).toGraph());
            assertThat(result.get(key).isEmpty()).as(key).isFalse();
        }
        return result;
    }

    /** Import each form of the study into an empty dataset, and compare the data. */
    private void assertSameAfterImport(String... keys) throws Exception {
        var study = dataset;
        var expected = content(keys);
        for (var form : List.of("", CHAIN, FIRST)) {
            dataset = study;
            var archive = archive(form).body();
            dataset = "copy-" + UUID.randomUUID();
            assertThat(send("PUT", "/datasets/" + dataset + "?type=STUDY", "").statusCode()).isEqualTo(201);
            var loaded = load(archive, "application/zip");
            assertThat(loaded.statusCode()).as(loaded.body()).isEqualTo(201);
            content(keys).forEach((key, graph) -> assertThat(graph.isIsomorphicWith(expected.get(key))).as(form + " " + key).isTrue());
        }
        dataset = study;
    }

    private void makeStudy() throws Exception {
        assertThat(send("PUT", "/" + dataset + "/time-resolutions", "{\"profiles\":{\"EQ\":\"daily\",\"SSH\":\"hourly\",\"SV\":\"hourly\",\"TP\":\"hourly\"}}",
                "Content-Type", "application/json").statusCode()).isEqualTo(201);
        var name = "study-" + UUID.randomUUID();
        var created = send("POST", "/" + dataset + "/studies", "{\"name\":\"" + name + "\"," + DAY + "}", "Content-Type", "application/json");
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        dataset = name;
    }

    // [utest->dsn~study-export~3]
    @Test
    void eachDifferenceCanStartFromTheFirstTime() throws Exception {
        study();
        var files = files(archive(FIRST));
        assertThat(files).hasSize(7).containsKeys(EQ, id('b'), SSH1, TP, SV).doesNotContainKeys(SSH2, SSH3);
        assertThat(files.values().stream().filter(file -> file.contains("dm:DifferenceModel"))).hasSize(2);
        var second = fileWith(files, "dm:DifferenceModel", ">ssh hour 2<", ">ssh 1<", supersedes(SSH1), T2);
        var third = fileWith(files, "dm:DifferenceModel", ">ssh hour 3<", ">ssh 1<", supersedes(SSH1), T3);

        // The second time is the same model in the two forms with differences. The third time is not.
        var chain = files(archive(CHAIN));
        assertThat(chain.get(second)).isEqualTo(files.get(second));
        var inChain = fileWith(chain, "dm:DifferenceModel", ">ssh hour 3<", ">ssh hour 2<", supersedes(second), T3);
        assertThat(inChain).isNotEqualTo(third);
        assertThat(files(archive(CHAIN + "&from=previous"))).isEqualTo(chain);
        // Each form gives its own models again, also after an export of the other forms.
        assertThat(files(archive("")).keySet()).containsExactlyInAnyOrder(EQ, id('b'), SSH1, SSH2, SSH3, TP, SV);
        assertThat(files(archive(FIRST))).isEqualTo(files);
        assertThat(files(archive(CHAIN))).isEqualTo(chain);
        assertThat(send("GET", "/" + dataset + "/cimxml?graph=cgmes:model:SSH&scenarioTime=" + T3 + mas(NORTH), null).body()).contains("FullModel rdf:about=\"urn:uuid:" + SSH3);
        assertSameAfterImport("EQ:example.org_north:20260101T003000Z", "SSH:example.org_north:20260101T003000Z", "SSH:example.org_north:20260101T013000Z",
                "SSH:example.org_north:20260101T023000Z", "TP:example.org_north:20260101T003000Z", "SV:example.org_north:20260101T003000Z");

        // One lost hour has no effect on the hours after it.
        var archive = archive(FIRST).body();
        files.remove(second);
        chain.remove(second);
        dataset = "lost-" + UUID.randomUUID();
        assertThat(send("PUT", "/datasets/" + dataset + "?type=STUDY", "").statusCode()).isEqualTo(201);
        assertThat(load(zip(chain.values().toArray(String[]::new)), "application/zip").statusCode()).isBetween(400, 499);
        load(files.values().toArray(String[]::new));
        assertThat(hour(T3)).contains("ssh hour 3");
        loadIntoNewDataset(archive);
        // An export of the copy keeps the identifiers of the difference models, and the chain in the copy gets its own model.
        assertThat(send("GET", "/" + dataset + "/cimxml?graph=cgmes:model:SSH&scenarioTime=" + T3 + mas(NORTH), null).body()).contains("urn:uuid:" + third);
        makeStudy();
        assertThat(files(archive(FIRST)).keySet()).contains(SSH1, second, third);
        assertThat(files(archive(CHAIN)).keySet()).contains(SSH1, second).doesNotContain(third, inChain);
    }

    private void rename(String time, String name) throws Exception {
        var graph = "GRAPH <cgmes:model:SSH> { ?s <http://iec.ch/TC57/CIM100#IdentifiedObject.name> ";
        var changed = send("POST", "/" + dataset + "/update?scenarioTime=" + time + mas(NORTH), "DELETE { " + graph + "?n } } INSERT { " + graph + "'" + name + "' } } WHERE { " + graph + "?n } }",
                "Content-Type", "application/sparql-update");
        assertThat(changed.statusCode()).as(changed.body()).isEqualTo(201);
    }

    private void newDataset() throws Exception {
        dataset = "receiver-" + UUID.randomUUID();
        assertThat(send("PUT", "/datasets/" + dataset + "?type=STUDY", "").statusCode()).isEqualTo(201);
    }

    private Map<String, byte[]> allForms() throws Exception {
        var result = new LinkedHashMap<String, byte[]>();
        for (var form : List.of("", FIRST, CHAIN)) {
            result.put(form, archive(form).body());
        }
        return result;
    }

    // [utest->dsn~difference-model-import~10]
    // [utest->dsn~study-export~3]
    @ParameterizedTest
    @ValueSource(strings = {"", T1, T2, T3})
    void aReceiverCanImportANewerArchiveInEachForm(String edited) throws Exception {
        study();
        var before = allForms();
        if (!edited.isEmpty()) {
            rename(edited, "changed");
        }
        var after = allForms();
        var expected = List.of(hour(T1), hour(T2), hour(T3));
        for (var one : before.entrySet()) {
            for (var two : after.entrySet()) {
                newDataset();
                assertThat(load(one.getValue(), "application/zip").statusCode()).isEqualTo(201);
                var loaded = load(two.getValue(), "application/zip");
                var name = "\"" + one.getKey() + "\", then \"" + two.getKey() + "\"";
                assertThat(loaded.statusCode()).as(name + loaded.body()).isIn(201, 204);
                assertThat(List.of(hour(T1), hour(T2), hour(T3))).as(name).isEqualTo(expected);
            }
        }
    }

    // [utest->dsn~difference-model-import~10]
    @Test
    void aNewerArchiveReplacesAnEditOfTheReceiver() throws Exception {
        study();
        var before = allForms();
        rename(T2, "from the sender");
        var after = allForms();
        for (var form : before.keySet()) {
            newDataset();
            assertThat(load(before.get(form), "application/zip").statusCode()).isEqualTo(201);
            rename(T2, "from the receiver");
            var loaded = load(after.get(form), "application/zip");
            assertThat(loaded.statusCode()).as(form + loaded.body()).isEqualTo(201);
            assertThat(hour(T2)).as(form).contains("from the sender").doesNotContain("from the receiver");
        }
    }

    // [utest->dsn~difference-model-import~10]
    @Test
    void twoDifferencesFromADifferentTimeNeedDifferentVersions() throws Exception {
        study();
        var files = files(archive(FIRST));
        var id = fileWith(files, ">ssh hour 2<");
        var second = files.get(id);
        var version = second.replaceAll("(?s)^.*Model.version>(\\d+)<.*$", "$1");
        newDataset();
        load(files.values().toArray(String[]::new));
        var other = second.replace(id, id('6')).replace("ssh hour 2", "a different source");
        assertProblem(load(other.getBytes(StandardCharsets.UTF_8), "application/rdf+xml"), 409, "model_conflict");
        assertThat(hour(T2)).contains("ssh hour 2");
        // The two models can also be in one request.
        newDataset();
        var all = new ArrayList<>(files.values());
        all.add(other);
        assertProblem(load(zip(all.toArray(String[]::new)), "application/zip"), 409, "model_conflict");
        load(files.values().toArray(String[]::new));
        load(other.replace("Model.version>" + version + "<", "Model.version>" + (Integer.parseInt(version) + 1) + "<"));
        assertThat(hour(T2)).contains("a different source");
    }

    // [utest->dsn~model-export~7]
    @ParameterizedTest
    @ValueSource(strings = {CHAIN, FIRST})
    void aUsualDifferenceDoesNotStartFromAModelOfASeries(String form) throws Exception {
        study();
        var full = archive("").body();
        var series = archive(form).body();
        var log = JsonMapper.shared().readTree(send("GET", "/" + dataset + "/cimxml/log", null).body()).get(0).get("id").asString();
        var study = dataset;
        rename(T3, "changed");
        var hour = "/cimxml?difference=true&graph=cgmes:model:SSH&scenarioTime=" + T3 + mas(NORTH);
        var usual = textOf(bytes(hour).body());
        // The model of the series has the version 2.
        assertThat(usual).contains("dm:DifferenceModel", supersedes(SSH3), "Model.version>3<");
        newDataset();
        assertThat(load(full, "application/zip").statusCode()).isEqualTo(201);
        load(usual);
        assertThat(hour(T3)).contains("changed");
        // A receiver of the archive names the exchange.
        dataset = study;
        var named = textOf(bytes(hour + "&exchange=" + log).body());
        assertThat(named).contains("dm:DifferenceModel", "Model.version>3<").doesNotContain(supersedes(SSH3));
        newDataset();
        assertThat(load(series, "application/zip").statusCode()).isEqualTo(201);
        load(named);
        assertThat(hour(T3)).contains("changed");
    }

    // [utest->dsn~study-export~3]
    @Test
    void theStartOfADifferenceMustBeCorrect() throws Exception {
        assertProblem(send("GET", "/" + dataset + "/study/cimxml?from=first", null), 400, "invalid");
        assertProblem(send("GET", "/" + dataset + "/study/cimxml?difference=false&from=previous", null), 400, "invalid");
        assertProblem(send("GET", "/" + dataset + "/study/cimxml?difference=true&from=last", null), 400, "invalid");
    }

    // [utest->dsn~study-export~3]
    @Test
    void anAuthorityCanStartLaterAndMissHours() throws Exception {
        var t4 = "2026-01-01T03:30:00Z";
        loadNorth();
        // The first authority has no data for the second hour, and the second authority has none for the first hour.
        load(model(SSH3, "SteadyStateHypothesis", NORTH, T3, 1, "north 3", EQ), model(id('6'), "SteadyStateHypothesis", NORTH, t4, 1, "north 4", EQ),
                model(id('a'), "CoreEquipment", SOUTH, T2, 1, "south eq"), model(id('7'), "SteadyStateHypothesis", SOUTH, T2, 1, "south 2", id('a')),
                model(id('8'), "SteadyStateHypothesis", SOUTH, T3, 1, "south 3", id('a')), model(id('9'), "SteadyStateHypothesis", SOUTH, t4, 1, "south 4", id('a')));
        makeStudy();
        var files = files(archive(FIRST));
        assertThat(files).containsKeys(SSH1, id('7'));
        assertThat(files.get(id('7'))).contains("md:FullModel");
        assertThat(files.values().stream().filter(file -> file.contains("dm:DifferenceModel"))).hasSize(4);
        fileWith(files, ">north 3<", ">ssh 1<", supersedes(SSH1));
        fileWith(files, ">north 4<", ">ssh 1<", supersedes(SSH1));
        fileWith(files, ">south 3<", ">south 2<", supersedes(id('7')));
        fileWith(files, ">south 4<", ">south 2<", supersedes(id('7')));
        assertSameAfterImport("SSH:example.org_north:20260101T003000Z", "SSH:example.org_north:20260101T023000Z", "SSH:example.org_north:20260101T033000Z",
                "SSH:example.org_south:20260101T013000Z", "SSH:example.org_south:20260101T023000Z", "SSH:example.org_south:20260101T033000Z");
        // The second hour is the first one of the second authority. Its later hours need it.
        files.remove(id('7'));
        newDataset();
        assertProblem(load(zip(files.values().toArray(String[]::new)), "application/zip"), 409, "model_conflict");
    }

    /** A model with the header of the newer specification. */
    private static String dataset(String id, String time, String name) {
        return CimXmlTest.dataset(id, "SSH", name).replace("http://example.org/border", NORTH).replace("2026-01-01T00:00:00Z", time);
    }

    // [utest->dsn~study-export~3]
    @Test
    void eachFormOfTheHeaderHasItsOwnFirstModel() throws Exception {
        var t4 = "2026-01-01T03:30:00Z";
        loadNorth();
        load(dataset(SSH2, T2, "ssh hour 2"), model(SSH3, "SteadyStateHypothesis", NORTH, T3, 1, "ssh hour 3", EQ), dataset(id('6'), t4, "ssh hour 4"));
        makeStudy();
        var files = files(archive(FIRST));
        fileWith(files, "dm:DifferenceModel", ">ssh hour 3<", ">ssh 1<", supersedes(SSH1));
        fileWith(files, "dcatcim:DifferenceSet", ">ssh hour 4<", ">ssh hour 2<", "previousVersion rdf:resource=\"urn:uuid:" + SSH2);
        // In the chain, each model has a different form than the model before it.
        assertThat(files(archive(CHAIN)).values()).noneMatch(file -> file.contains("dm:DifferenceModel") || file.contains("dcatcim:DifferenceSet"));
        assertSameAfterImport("SSH:example.org_north:20260101T003000Z", "SSH:example.org_north:20260101T013000Z", "SSH:example.org_north:20260101T023000Z",
                "SSH:example.org_north:20260101T033000Z");
    }

    // [utest->dsn~period-export~2]
    // [utest->dsn~export-file-names~2]
    @Test
    void anExportContainsAllTimesOfAPeriod() throws Exception {
        loadNorth();
        load(model(SSH2, "SteadyStateHypothesis", NORTH, T2, 1, "ssh hour 2", EQ), model(SSH3, "SteadyStateHypothesis", NORTH, T3, 1, "ssh hour 3", EQ));
        assertThat(send("PUT", "/" + dataset + "/time-resolutions", "{\"profiles\":{\"EQ\":\"daily\",\"SSH\":\"hourly\",\"SV\":\"hourly\",\"TP\":\"hourly\"}}",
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
        // An EQ that applies to the complete day needs no copy.
        assertThat(send("PUT", "/" + dataset + "/time-resolutions?branch=future", "{\"profiles\":{\"EQ\":\"daily\"}}", "Content-Type", "application/json").statusCode()).isIn(200, 201);
        var later = copy(T1, "2026-01-01T05:30:00Z");
        assertThat(later.statusCode()).as(later.body()).isEqualTo(201);
        assertThat(later.body()).contains("2026-01-01T05:30:00Z: SSH\"");
        assertThat(profiles("2026-01-01T05:30:00Z")).containsExactlyInAnyOrder("EQ", "SSH");
    }

    // [utest->dsn~study-export~3]
    @Test
    void oldResultsAreNotInTheArchive() throws Exception {
        study();
        var update = "DELETE { GRAPH <cgmes:model:SSH> { ?s ?p 'ssh 1' } } INSERT { GRAPH <cgmes:model:SSH> { ?s ?p 'new' } } WHERE { GRAPH <cgmes:model:SSH> { ?s ?p 'ssh 1' } }";
        assertThat(send("POST", "/" + dataset + "/update?scenarioTime=" + T1 + mas(NORTH), update, "Content-Type", "application/sparql-update").statusCode()).isEqualTo(201);
        var archive = archive("");
        assertThat(files(archive).values()).hasSize(5).noneMatch(file -> file.contains(">sv<") || file.contains(">ssh 1<"));
        assertThat(archive.headers().firstValue("Cimnemom-Left-Out")).contains("2");
        var log = JsonMapper.shared().readTree(send("GET", "/" + dataset + "/cimxml/log", null).body());
        assertThat(log.get(0).get("detail").asString()).contains("does not contain 2 models");
    }

    // [utest->dsn~time-copy~3]
    // [utest->dsn~model-export~7]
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

    private HttpResponse<String> change(String update) throws Exception {
        var changed = send("POST", "/" + dataset + "/update?scenarioTime=" + T1 + mas(NORTH), update, "Content-Type", "application/sparql-update");
        assertThat(changed.statusCode()).as(changed.body()).isEqualTo(201);
        return changed;
    }

    /** A difference model cannot contain a changed blank node. The receiver then gets the full model. */
    // [utest->dsn~difference-model-export~7]
    @Test
    void aChangedBlankNodeNeedsAFullModel() throws Exception {
        loadNorth();
        change("INSERT { GRAPH <cgmes:model:SSH> { ?s <http://iec.ch/TC57/CIM100#Location.mainAddress> [ a <http://iec.ch/TC57/CIM100#StreetAddress> ] } } "
                + "WHERE { GRAPH <cgmes:model:SSH> { ?s <http://iec.ch/TC57/CIM100#IdentifiedObject.name> ?n } }");
        var path = "/cimxml?difference=true&graph=cgmes:model:SSH&graph=cgmes:model:EQ&scenarioTime=" + T1 + mas(NORTH);
        var archive = bytes(path);
        assertThat(archive.statusCode()).as(new String(archive.body(), StandardCharsets.UTF_8)).isEqualTo(200);
        assertThat(textOf(archive.body())).contains("md:FullModel", "StreetAddress", supersedes(SSH1)).doesNotContain("dm:DifferenceModel");
        var one = bytes("/cimxml?difference=true&graph=cgmes:model:SSH&scenarioTime=" + T1 + mas(NORTH));
        assertThat(one.statusCode()).as(new String(one.body(), StandardCharsets.UTF_8)).isEqualTo(200);
        assertThat(textOf(one.body())).contains("md:FullModel", "StreetAddress").doesNotContain("dm:DifferenceModel");
        // The blank node is equal in the next two versions. Thus the difference does not contain it.
        change("DELETE { GRAPH <cgmes:model:SSH> { ?s ?p ?n } } INSERT { GRAPH <cgmes:model:SSH> { ?s ?p 'new' } } "
                + "WHERE { BIND(<http://iec.ch/TC57/CIM100#IdentifiedObject.name> AS ?p) GRAPH <cgmes:model:SSH> { ?s ?p ?n } }");
        assertThat(textOf(bytes("/cimxml?difference=true&graph=cgmes:model:SSH&scenarioTime=" + T1 + mas(NORTH)).body())).contains("dm:DifferenceModel", ">new<").doesNotContain("StreetAddress");
    }

    /** Only the older form of the header has no language tags. Before the first full model, the export must not register a model that nobody gets. */
    // [utest->dsn~difference-model-export~7]
    @Test
    void aNewFormOfTheHeaderCanNeedAFullModel() throws Exception {
        load(CimXmlTest.dataset(id('6'), "BD", "a").replace("<cim:IdentifiedObject.name>", "<cim:IdentifiedObject.name xml:lang=\"en\">"));
        load(CimXmlTest.full(id('7'), "b", false).replace(NORTH, "http://example.org/border").replace("http://example.org/TestEquipment/1.0", "http://iec.ch/TC57/ns/CIM/EquipmentBoundary-EU/3.0")
                .replace("</md:FullModel>", "<md:Model.scenarioTime>2026-01-01T00:00:00Z</md:Model.scenarioTime><md:Model.version>2</md:Model.version></md:FullModel>"));
        var file = bytes("/cimxml?difference=true&base=urn:uuid:" + id('6') + "&graph=cgmes:boundary:EQ&scenarioTime=" + T1);
        assertThat(file.statusCode()).as(new String(file.body(), StandardCharsets.UTF_8)).isEqualTo(200);
        assertThat(textOf(file.body())).contains("md:FullModel", ">b<").doesNotContain("dm:DifferenceModel");
    }
}
