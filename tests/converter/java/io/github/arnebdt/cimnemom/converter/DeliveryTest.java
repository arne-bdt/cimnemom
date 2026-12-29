package io.github.arnebdt.cimnemom.converter;

import static io.github.arnebdt.cimnemom.converter.Cim.V2;
import static io.github.arnebdt.cimnemom.converter.Cim.V3;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.function.BiFunction;
import java.util.stream.IntStream;
import java.util.zip.ZipInputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Complete deliveries: a grid of two areas and two hours that is only for these tests, and the grids of ReliCapGrid. */
// [utest->dsn~conversion-delivery~2]
// [utest->dsn~conversion-files~2]
// [utest->dsn~conversion-way-back~1]
class DeliveryTest {
    private static final Path TWO_AREAS = Path.of("tests/converter/resources/two-areas");

    private record Output(Map<String, String> files, List<ConversionRecord> records, Map<String, String> skipped, Map<String, String> copies) {
        List<Source> sources() {
            return files.entrySet().stream().map(file -> Source.of(file.getKey(), file.getValue().getBytes(StandardCharsets.UTF_8))).toList();
        }

        Output with(String name, String before, String after) {
            var changed = new TreeMap<>(files);
            assertThat(changed.get(name)).contains(before);
            changed.put(name, changed.get(name).replace(before, after));
            return new Output(changed, records, skipped, copies);
        }

        Map<String, Map<String, List<String>>> objects(String name) {
            return Cim.read(files.get(name).getBytes(StandardCharsets.UTF_8), new TreeMap<>());
        }

        Map<String, List<String>> header(String name) {
            var header = new TreeMap<String, List<String>>();
            Cim.read(files.get(name).getBytes(StandardCharsets.UTF_8), header);
            return header;
        }

        ConversionRecord record(String file, ModelKind kind) {
            return records.stream().filter(record -> record.file().equals(file) && record.kind() == kind).findFirst().orElseThrow();
        }
    }

    private static List<Source> twoAreas() throws IOException {
        try (var files = Files.list(TWO_AREAS)) {
            return files.sorted().map(Source::of).toList();
        }
    }

    private static Output convert(List<Source> sources, CgmesVersion target, Options options, List<ConversionRecord> earlier, int threads) throws IOException {
        var files = new ConcurrentHashMap<String, ByteArrayOutputStream>();
        var result = Delivery.convert(sources, target, options, earlier, name -> {
            var out = new ByteArrayOutputStream();
            assertThat(files.put(name, out)).isNull();
            return out;
        }, threads);
        var texts = new TreeMap<String, String>();
        files.forEach((name, bytes) -> texts.put(name, bytes.toString(StandardCharsets.UTF_8)));
        return new Output(texts, result.records(), result.skipped(), result.copies());
    }

    private static Output convert(List<Source> sources, CgmesVersion target, List<ConversionRecord> earlier) throws IOException {
        return convert(sources, target, Options.WORKING_DATA, earlier, 4);
    }

    /** All statements of all files, for each kind of file. */
    private static Map<String, Map<String, List<String>>> content(List<Source> sources) throws IOException {
        var result = new TreeMap<String, Map<String, List<String>>>();
        for (var source : sources) {
            try (var in = source.open()) {
                var header = new TreeMap<String, List<String>>();
                var objects = Cim.read(in.readAllBytes(), header);
                var prefix = header.get("id").getFirst() + " ";
                result.put(prefix, header);
                objects.forEach((id, object) -> {
                    object.values().forEach(values -> values.sort(null));
                    result.put(prefix + id, object);
                });
            }
        }
        return result;
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void fromVersion2To3AndBackGivesTheSameFiles(boolean nodes) throws IOException {
        var next = convert(twoAreas(), V3, nodes ? Options.EXCHANGE : Options.WORKING_DATA, List.of(), 4);
        assertThat(next.files()).containsOnlyKeys("BD_EQ.xml", "A_EQ.xml", "A_SSH.xml", "A_SSH_2.xml", "A_TP.xml", "A_TP_2.xml", "A_SV.xml", "AB_SV.xml", "A_DL.xml", "A_GL.xml",
                "B_EQ.xml", "B_SSH.xml", "B_TP.xml");
        assertThat(next.files().values()).noneMatch(text -> text.contains("CIM-schema-cim16") || text.contains("SchemaExtension/3/1"));
        assertThat(next.files().get("A_EQ.xml").contains("cim:ConnectivityNode ")).isEqualTo(nodes);

        var back = convert(next.sources(), V2, next.records());
        assertThat(back.files()).hasSize(14).containsKey("BD_TP.xml");
        assertThat(content(back.sources())).isEqualTo(content(twoAreas()));
    }

    @Test
    void withoutARecordOnlyIdentifiersAndLostValuesAreDifferent() throws IOException {
        var next = convert(twoAreas(), V3, List.of());
        var back = convert(next.sources(), V2, List.of());
        assertThat(back.files()).hasSize(14).containsKey("BD_EQ_TPBD.xml");
        var again = convert(back.sources(), V3, List.of());
        for (var file : List.of("A_EQ.xml", "A_SSH.xml", "A_SSH_2.xml", "A_TP.xml", "B_EQ.xml", "B_SSH.xml", "BD_EQ.xml", "A_SV.xml", "AB_SV.xml")) {
            assertThat(again.objects(file)).as(file).isEqualTo(next.objects(file));
        }
        var equipment = back.objects("A_EQ.xml");
        assertThat(equipment.get(Identifiers.uuid("A_GU")).get("cim:GeneratingUnit.initialP")).containsExactly("38");
    }

    @Test
    void theExportOfWorkingDataGetsNodesAndReturnsWithBothRecords() throws IOException {
        var working = convert(twoAreas(), V3, List.of());
        var export = convert(working.sources(), V3, Options.EXCHANGE, List.of(), 2);
        assertThat(export.objects("A_EQ.xml").values().stream().filter(object -> object.get("type").contains("cim:ConnectivityNode"))).hasSize(3);
        assertThat(export.objects("A_EQ.xml").values().stream().filter(object -> object.get("type").contains("cim:Terminal")))
                .allMatch(object -> object.containsKey("cim:Terminal.ConnectivityNode"));
        var back = convert(export.sources(), V2, working.records());
        var expected = convert(working.sources(), V2, working.records());
        for (var file : expected.files().keySet()) {
            assertThat(back.objects(file)).as(file).isEqualTo(expected.objects(file));
        }
    }

    @Test
    void h11_allHeadersNameFilesOfTheDelivery() throws IOException {
        var next = convert(twoAreas(), V3, List.of());
        assertThat(next.header("A_TP_2.xml").get("Model.DependentOn")).isEqualTo(next.header("A_SSH_2.xml").get("id"));
        assertThat(next.header("A_SSH_2.xml").get("Model.DependentOn")).isEqualTo(next.header("A_EQ.xml").get("id"));
        assertThat(next.header("A_EQ.xml").get("Model.DependentOn")).isEqualTo(next.header("BD_EQ.xml").get("id"));
        var back = convert(next.sources(), V2, List.of());
        assertThat(back.header("A_TP.xml").get("Model.DependentOn")).containsExactlyInAnyOrder(back.header("A_EQ.xml").get("id").getFirst(),
                back.header("BD_EQ_TPBD.xml").get("id").getFirst());
        assertThat(back.header("A_SSH.xml").get("Model.DependentOn")).isEqualTo(back.header("A_EQ.xml").get("id"));

        assertThat(next.header("A_SV.xml").get("Model.DependentOn")).isEqualTo(next.header("A_TP.xml").get("id"));
        assertThat(next.header("AB_SV.xml").get("Model.DependentOn")).containsExactlyInAnyOrder(next.header("A_TP.xml").get("id").getFirst(),
                next.header("B_TP.xml").get("id").getFirst());
        assertThat(back.header("A_SV.xml").get("Model.DependentOn")).containsExactlyInAnyOrder(back.header("A_TP.xml").get("id").getFirst(),
                back.header("A_SSH.xml").get("id").getFirst(), back.header("BD_EQ_TPBD.xml").get("id").getFirst());
        assertThat(back.header("AB_SV.xml").get("Model.DependentOn")).hasSize(5);
    }

    /** Each file of version 3.0 for the results has the state of the switches. An SV without an authority contains both grids. */
    @Test
    void s2_theStateOfTheSwitchesComesFromSsh() throws IOException {
        var next = convert(twoAreas(), V3, List.of());
        assertThat(switches(next, "A_SV.xml")).containsExactly(Map.entry(Identifiers.uuid("A_SW"), "false"));
        assertThat(switches(next, "AB_SV.xml")).containsOnlyKeys(Identifiers.uuid("A_SW"), Identifiers.uuid("B_SW"));
    }

    /** Some files name all TP files, but not each SSH. The state must not come from normalOpen if the delivery contains the SSH. */
    @Test
    void s2_anSshThatTheHeaderDoesNotNameGivesItsStatesToo() throws IOException {
        var sources = changed("AB_SV.xml", text -> text.replace("<md:Model.DependentOn rdf:resource=\"urn:uuid:bbbbbbbb-0000-4000-8000-000000000002\"/>", ""), null);
        sources.removeIf(source -> source.name().equals("B_SSH.xml"));
        for (var state : List.of("true", "false")) {
            var given = new ArrayList<>(sources);
            given.add(Source.of("B_SSH.xml", Files.readString(TWO_AREAS.resolve("B_SSH.xml")).replaceAll("Switch.open>(true|false)", "Switch.open>" + state)
                    .getBytes(StandardCharsets.UTF_8)));
            assertThat(switches(convert(given, V3, List.of()), "AB_SV.xml")).containsEntry(Identifiers.uuid("B_SW"), state);
        }
    }

    /** The official merged grids of version 3.0 have one TP for all areas. It names the SSH of each area. */
    @Test
    void oneTpForTwoGridsBelongsToBothEqFiles() throws IOException {
        var next = convert(twoAreas(), V3, List.of());
        var body = next.files().get("B_TP.xml");
        body = body.substring(body.indexOf("</md:FullModel>") + "</md:FullModel>".length());
        // Both files contain the nodes of the boundary.
        for (var name : List.of("BD_TN", "BD_CN")) {
            body = body.replaceAll("(?s)<(cim:\\w+) rdf:\\w+=\"#?_" + Identifiers.uuid(name) + "\">.*?</\\1>", "");
        }
        var state = next.header("B_SSH.xml").get("id").getFirst();
        var files = new TreeMap<>(next.files());
        files.keySet().removeAll(List.of("A_TP.xml", "B_TP.xml", "A_TP_2.xml", "A_SSH_2.xml", "A_SV.xml", "AB_SV.xml"));
        files.put("AB_TP.xml", next.files().get("A_TP.xml").replace("</md:FullModel>", "<md:Model.DependentOn rdf:resource=\"urn:uuid:" + state + "\"/></md:FullModel>")
                .replace("</rdf:RDF>", body));
        var back = convert(new Output(files, List.of(), Map.of(), Map.of()).sources(), V2, List.of());
        assertThat(back.header("AB_TP.xml").get("Model.DependentOn")).containsExactlyInAnyOrder(back.header("A_EQ.xml").get("id").getFirst(),
                back.header("B_EQ.xml").get("id").getFirst(), back.header("BD_EQ_TPBD.xml").get("id").getFirst());
        assertThat(back.record("AB_TP.xml", ModelKind.TP).count(EntryKind.MISSING)).isZero();
        var again = convert(back.sources(), V3, back.records());
        assertThat(again.header("AB_TP.xml").get("Model.DependentOn")).hasSize(2);
        assertThat(content(again.sources())).isEqualTo(content(new Output(files, List.of(), Map.of(), Map.of()).sources()));
        var alone = convert(back.sources(), V3, List.of());
        assertThat(alone.header("AB_TP.xml").get("Model.DependentOn")).containsExactlyInAnyOrder(alone.header("A_SSH.xml").get("id").getFirst(),
                alone.header("B_SSH.xml").get("id").getFirst());
    }

    private static Map<String, String> switches(Output output, String name) {
        var result = new TreeMap<String, String>();
        output.objects(name).values().stream().filter(object -> object.get("type").contains("cim:SvSwitch"))
                .forEach(object -> result.put(object.get("cim:SvSwitch.Switch").getFirst(), object.get("cim:SvSwitch.open").getFirst()));
        return result;
    }

    @Test
    void l6_hoursWithDifferentLimitsNeedMoreThanOneEq() throws IOException {
        var next = convert(twoAreas(), V3, List.of()).with("A_SSH_2.xml", ">720</cim:CurrentLimit.value>", ">650</cim:CurrentLimit.value>");
        var back = convert(next.sources(), V2, next.records());
        assertThat(back.files()).hasSize(15).containsKeys("A_EQ.xml", "A_EQ_2.xml");
        assertThat(back.objects("A_EQ.xml").get("A_CL2").get("cim:CurrentLimit.value")).containsExactly("720");
        assertThat(back.objects("A_EQ_2.xml").get("A_CL2").get("cim:CurrentLimit.value")).containsExactly("650");
        assertThat(back.header("A_EQ.xml").get("id")).containsExactly("aaaaaaaa-0000-4000-8000-000000000001");
        assertThat(back.header("A_EQ_2.xml").get("Model.Supersedes")).containsExactly("aaaaaaaa-0000-4000-8000-000000000001");
        assertThat(back.header("A_SSH.xml").get("Model.DependentOn")).isEqualTo(back.header("A_EQ.xml").get("id"));
        assertThat(back.header("A_SSH_2.xml").get("Model.DependentOn")).isEqualTo(back.header("A_EQ_2.xml").get("id"));
        assertThat(back.header("A_TP_2.xml").get("Model.DependentOn")).contains(back.header("A_EQ_2.xml").get("id").getFirst());
        assertThat(back.records().stream().flatMap(record -> record.entries().stream()).filter(entry -> entry.rule() == Rule.L6)).hasSize(2);
    }

    /** A user changes the power of a machine in version 3.0. The change arrives in 2.4.15, and all other values are the original ones. */
    @Test
    void aChangeOfAUserIsTheOnlyDifference() throws IOException {
        var next = convert(twoAreas(), V3, List.of()).with("A_SSH.xml", ">-38</cim:RotatingMachine.p>", ">-45.5</cim:RotatingMachine.p>");
        var back = convert(next.sources(), V2, next.records());
        var expected = content(twoAreas());
        var actual = content(back.sources());
        var machine = "aaaaaaaa-1111-4111-8111-000000000003";
        assertThat(back.objects("A_SSH.xml").get(machine).get("cim:RotatingMachine.p")).containsExactly("-45.5");
        assertThat(back.header("A_SSH.xml").get("Model.modelingAuthoritySet")).containsExactly("http://example.org/A");
        assertThat(back.header("A_SSH.xml").get("Model.Supersedes")).containsExactly("aaaaaaaa-0000-4000-8000-000000000002");
        var state = back.objects("A_SSH.xml");
        var before = Cim.read(Files.readAllBytes(TWO_AREAS.resolve("A_SSH.xml")), new TreeMap<>());
        state.get(machine).put("cim:RotatingMachine.p", before.get(machine).get("cim:RotatingMachine.p"));
        assertThat(state).isEqualTo(before);
        expected.keySet().removeIf(key -> key.startsWith("aaaaaaaa-0000-4000-8000-000000000002"));
        // SV names its SSH, thus it gets a new header, too. All other files are equal, also their headers.
        for (var variables : List.of("aaaaaaaa-0000-4000-8000-000000000004 ", "cccccccc-0000-4000-8000-000000000004 ")) {
            assertThat(actual).doesNotContainKey(variables);
            expected.keySet().removeIf(key -> key.startsWith(variables));
        }
        assertThat(back.objects("A_SV.xml")).isEqualTo(Cim.read(Files.readAllBytes(TWO_AREAS.resolve("A_SV.xml")), new TreeMap<>()));
        expected.forEach((key, value) -> assertThat(actual.get(key)).as(key).isEqualTo(value));
    }

    @Test
    void b5_aChangedBoundaryPointIsInTheRecord() throws IOException {
        var next = convert(twoAreas(), V3, List.of()).with("BD_EQ.xml", ">Alpha</eu:BoundaryPoint.fromEndName>", ">New</eu:BoundaryPoint.fromEndName>");
        var back = convert(next.sources(), V2, next.records());
        assertThat(back.objects("BD_EQ.xml").get("BD_CN").get("eu:ConnectivityNode.fromEndName")).containsExactly("New");
        assertThat(back.record("BD_EQ.xml", ModelKind.TPBD).count(EntryKind.WARNING)).isEqualTo(2);
    }

    @Test
    void theNumberOfThreadsHasNoEffect() throws IOException {
        var expected = convert(twoAreas(), V3, Options.EXCHANGE, List.of(), 1);
        for (int threads : new int[] {2, 8}) {
            assertThat(convert(twoAreas(), V3, Options.EXCHANGE, List.of(), threads)).isEqualTo(expected);
        }
        var reversed = new ArrayList<>(twoAreas());
        java.util.Collections.reverse(reversed);
        assertThat(convert(reversed, V3, Options.EXCHANGE, List.of(), 3)).isEqualTo(expected);
    }

    /** One index and one converter in many threads, each with its own output. */
    @Test
    void severalThreadsCanUseOneIndex() throws Exception {
        var converter = new CgmesConverter(Options.WORKING_DATA);
        var equipment = converter.index(Source.of(TWO_AREAS.resolve("A_EQ.xml")));
        var state = converter.index(Source.of(TWO_AREAS.resolve("A_SSH.xml")));
        BiFunction<FileIndex, FileIndex, String> task = (file, other) -> {
            var result = Cim.convert(Options.WORKING_DATA, file, V3, Dependencies.of(other));
            return result.text() + result.record();
        };
        var expected = List.of(task.apply(equipment, state), task.apply(state, equipment));
        try (var executor = Executors.newFixedThreadPool(8)) {
            var results = executor.invokeAll(IntStream.range(0, 200).<java.util.concurrent.Callable<String>>mapToObj(i -> () ->
                    i % 2 == 0 ? task.apply(equipment, state) : task.apply(state, equipment)).toList());
            for (int i = 0; i < results.size(); i++) {
                assertThat(results.get(i).get()).isEqualTo(expected.get(i % 2));
            }
        }
    }

    @Test
    void h15_missingOrContradictoryFilesGiveAnError() throws IOException {
        var next = convert(twoAreas(), V3, List.of());
        assertThatThrownBy(() -> convert(next.sources().stream().filter(source -> !source.name().equals("A_EQ.xml")).toList(), V2, List.of()))
                .extracting("rule").isEqualTo(Rule.H15);
        assertThatThrownBy(() -> convert(next.sources().stream().filter(source -> !source.name().contains("_TP")).toList(), V2, List.of()))
                .extracting("rule").isEqualTo(Rule.T1);
        var twice = new ArrayList<>(next.sources());
        twice.add(Source.of("other.xml", next.files().get("A_EQ.xml").replace(">15<", ">16<").getBytes(StandardCharsets.UTF_8)));
        assertThatThrownBy(() -> convert(twice, V2, List.of())).hasMessageContaining("same model identifier").extracting("rule").isEqualTo(Rule.H15);
        assertThatThrownBy(() -> convert(next.sources(), V3, List.of())).hasMessageContaining("already has the version 3.0");
    }

    @Test
    void p5_twoGridsCannotUseOneContainerOfTheBoundary() {
        var boundary = Source.of("BD.xml", Cim.document(V3, Cim.header("bd", Cim.profile(V3, ModelKind.EQBD)), Cim.object("cim:VoltageLevel v"))
                .getBytes(StandardCharsets.UTF_8));
        var sources = new ArrayList<>(List.of(boundary));
        for (var name : List.of("a", "b")) {
            sources.add(Source.of(name, Cim.document(V3, Cim.header(name, Cim.profile(V3, ModelKind.EQ)),
                    Cim.object("cim:EnergyConsumer c" + name, "cim:Equipment.EquipmentContainer #v")).getBytes(StandardCharsets.UTF_8)));
        }
        assertThatThrownBy(() -> convert(sources, V2, List.of())).extracting("rule").isEqualTo(Rule.P5);
    }

    /** ReliCapGrid has two grids with connectivity nodes. Its boundary files have a header of a different kind, thus they are not here. */
    @Test
    void reliCapGridIsTheSameAfterBothWays() throws IOException {
        var sources = new ArrayList<Source>();
        try (var zip = new ZipInputStream(Files.newInputStream(Path.of("src/demo/grids.zip")))) {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                if (entry.getName().matches(".*_(EQ|SSH|TP|SV)_1.xml")) {
                    sources.add(Source.of(entry.getName(), zip.readAllBytes()));
                }
            }
        }
        assertThat(sources).hasSize(8);
        var old = convert(sources, V2, List.of());
        assertThat(old.skipped()).isEmpty();
        assertThat(old.files()).hasSize(8);
        var svedala = "20220615T2230Z__Svedala_EQ_1.xml";
        assertThat(old.record(svedala, ModelKind.EQ).count(EntryKind.LOST)).isEqualTo(14);
        assertThat(old.record(svedala, ModelKind.EQ).entries()).noneMatch(entry -> entry.kind() == EntryKind.UNKNOWN);
        assertThat(old.header(svedala).get("Model.profile")).containsExactly("http://entsoe.eu/CIM/EquipmentCore/3/1", "http://entsoe.eu/CIM/EquipmentOperation/3/1");

        var again = convert(old.sources(), V3, old.records());
        assertThat(content(again.sources())).isEqualTo(content(sources));
    }

    private static List<Source> changed(String name, java.util.function.UnaryOperator<String> change, String copy) throws IOException {
        var sources = new ArrayList<>(twoAreas());
        var text = Files.readString(TWO_AREAS.resolve(name));
        assertThat(change.apply(text)).isNotEqualTo(text);
        if (copy == null) {
            sources.removeIf(source -> source.name().equals(name));
        }
        sources.add(Source.of(copy == null ? name : copy, change.apply(text).getBytes(StandardCharsets.UTF_8)));
        return sources;
    }

    /** The header of SSH names an EQ that is not in the delivery. */
    @Test
    void h15_anEqOnlyBecauseOfTheAuthorityGivesAWarningOrAnError() throws IOException {
        var other = convert(changed("A_SSH.xml", text -> text.replace("DependentOn rdf:resource=\"urn:uuid:aaaaaaaa", "DependentOn rdf:resource=\"urn:uuid:cccccccc"), null), V3, List.of());
        assertThat(other.record("A_SSH.xml", ModelKind.SSH).entries()).anySatisfy(entry -> {
            assertThat(entry.rule()).isEqualTo(Rule.H15);
            assertThat(entry.kind()).isEqualTo(EntryKind.WARNING);
            assertThat(entry.items().getFirst().after()).isEqualTo("aaaaaaaa-0000-4000-8000-000000000001");
        });
        assertThat(other.record("A_SSH_2.xml", ModelKind.SSH).entries()).noneMatch(entry -> entry.rule() == Rule.H15);

        var sources = changed("A_EQ.xml", text -> text.replace("aaaaaaaa-0000-4000-8000-000000000001", "aaaaaaaa-0000-4000-8000-000000000011")
                .replace("CurrentLimit.value>600", "CurrentLimit.value>999"), "A_EQ_v2.xml");
        // The header selects one of the two versions.
        assertThat(convert(sources, V3, List.of()).objects("A_SSH.xml").get(Identifiers.uuid("A_CL1")).get("cim:CurrentLimit.value")).containsExactly("600");
        sources.removeIf(source -> source.name().equals("A_SSH.xml"));
        sources.add(Source.of("A_SSH.xml", Files.readString(TWO_AREAS.resolve("A_SSH.xml")).replaceAll("<md:Model.DependentOn.*", "")
                .getBytes(StandardCharsets.UTF_8)));
        assertThatThrownBy(() -> convert(sources, V3, List.of())).hasMessageContaining("A_EQ_v2.xml").extracting("rule").isEqualTo(Rule.H15);
    }

    @Test
    void b4_theHeaderSelectsTheBoundary() throws IOException {
        var next = convert(changed("BD_TP.xml", text -> text.replace("11111111-0000-4000-8000-000000000002", "11111111-0000-4000-8000-000000000009")
                .replace("Border 1<", "Other<"), "AA_new.xml"), V3, List.of());
        assertThat(next.objects("A_TP.xml").get(Identifiers.uuid("BD_TN")).get("cim:IdentifiedObject.name")).containsExactly("Border 1");
    }

    @Test
    void l6_twoTextsOfOneNumberNeedOnlyOneEq() throws IOException {
        var next = convert(twoAreas(), V3, List.of()).with("A_SSH_2.xml", ">720</cim:CurrentLimit.value>", ">720.0</cim:CurrentLimit.value>");
        assertThat(convert(next.sources(), V2, next.records()).files()).containsKey("A_EQ.xml").doesNotContainKey("A_EQ_2.xml");
    }

    @Test
    void aFileWithTheSameContentIsInTheResult() throws IOException {
        var sources = new ArrayList<>(twoAreas());
        sources.add(Source.of("copy.xml", Files.readAllBytes(TWO_AREAS.resolve("A_SSH.xml"))));
        var next = convert(sources, V3, List.of());
        assertThat(next.copies()).containsExactly(Map.entry("copy.xml", "A_SSH.xml"));
        assertThat(next.files()).doesNotContainKey("copy.xml");
    }

    /** Complete files of version 3.0 for one hour. As in the official grids for one operator, TP has no node for the boundary point. */
    private static Map<String, String> withoutBoundaryNodes() throws IOException {
        var files = new TreeMap<>(convert(twoAreas(), V3, Options.EXCHANGE, List.of(), 4).files());
        files.keySet().removeIf(name -> name.endsWith("_2.xml"));
        var node = Identifiers.uuid("BD_TN");
        for (var name : List.of("A_TP.xml", "B_TP.xml")) {
            var topology = files.get(name).replaceAll("(?s)  <cim:TopologicalNode rdf:ID=\"_" + node + "\">.*?</cim:TopologicalNode>\n", "")
                    .replaceAll("(?s)  <cim:(Terminal|ConnectivityNode) rdf:about=\"[^\"]*\">\\s*<[^>]*#_" + node + "\"/>\\s*</cim:\\w+>\n", "");
            assertThat(topology).doesNotContain(node).isNotEqualTo(files.get(name));
            files.put(name, topology);
        }
        return files;
    }

    @Test
    void b5_oneGridOfVersion3WithoutANodeForTheBoundaryPoint() throws IOException {
        var files = withoutBoundaryNodes();
        files.keySet().removeIf(name -> name.startsWith("B_"));
        var one = new Output(files, List.of(), Map.of(), Map.of());

        var old = convert(one.sources(), V2, List.of());
        var made = old.objects("BD_EQ_TPBD.xml").get(Identifiers.uuid("BD_CN")).get("cim:ConnectivityNode.TopologicalNode").getFirst();
        assertThat(old.objects("BD_EQ_TPBD.xml")).containsKey(made);
        for (var terminal : List.of("A_T_L2", "A_T_X")) {
            assertThat(old.objects("A_TP.xml").get(Identifiers.uuid(terminal)).get("cim:Terminal.TopologicalNode")).containsExactly(made);
        }
        var again = convert(old.sources(), V3, Options.EXCHANGE, old.records(), 4);
        assertThat(content(again.sources())).isEqualTo(content(one.sources()));
    }

    /** The new node has the base voltage of the first grid. The original files of the second one must return, too. */
    @Test
    void b5_twoGridsWithDifferentBaseVoltagesAtTheBoundaryPoint() throws IOException {
        var line = "<cim:ConductingEquipment.BaseVoltage rdf:resource=\"#_";
        var two = new Output(withoutBoundaryNodes(), List.of(), Map.of(), Map.of())
                .with("B_EQ.xml", line + Identifiers.uuid("BV110"), line + Identifiers.uuid("B_BV20"));

        var old = convert(two.sources(), V2, List.of());
        var made = old.objects("BD_EQ_TPBD.xml").get(Identifiers.uuid("BD_CN")).get("cim:ConnectivityNode.TopologicalNode").getFirst();
        assertThat(old.objects("BD_EQ_TPBD.xml").get(made).get("cim:TopologicalNode.BaseVoltage")).containsExactly(Identifiers.uuid("BV110"));
        var again = convert(old.sources(), V3, Options.EXCHANGE, old.records(), 4);
        assertThat(content(again.sources())).isEqualTo(content(two.sources()));
    }
}
