package io.github.arnebdt.cimnemom.nmm;

import io.github.arnebdt.cimnemom.nmm.model.SchemasTest;
import de.soptim.opencgmes.cimxml.graph.CimHeaderForm;
import io.github.arnebdt.cimnemom.nmm.exchange.Importer;
import io.github.arnebdt.cimnemom.nmm.model.CimXml;
import io.github.arnebdt.cimnemom.nmm.model.ModelHeaders;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.Schemas;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.register.Register;
import io.github.arnebdt.cimnemom.store.VersionStore.NewCommit;
import io.github.arnebdt.cimnemom.store.VersionStore;
import io.github.arnebdt.cimnemom.store.log.MemoryEventLogs;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.State;
import io.github.arnebdt.cimnemom.version.Uuid7;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

public class CimXmlTest {

    public static final String M1 = "11111111-1111-4111-8111-111111111111";
    public static final String M2 = "22222222-2222-4222-8222-222222222222";
    private static final String M3 = "33333333-3333-4333-8333-333333333333";
    private static final String M4 = "44444444-4444-4444-8444-444444444444";
    private static final String B1 = "b1111111-1111-4111-8111-111111111111";
    private static final String B2 = "b2222222-2222-4222-8222-222222222222";
    private static final Commit.Info INFO = new Commit.Info("Ada", "import");

    private static final Schemas SMALL = SchemasTest.read("small");
    private static final Schemas CGMES = SchemasTest.read("cgmes-3.0");

    private static final Schemas ALL = CGMES.with(SchemasTest.read("ncp-2.5.0").profiles());

    private VersionStore store;
    private Register register;
    private CimXml cimXml;

    @BeforeEach
    void open() {
        reset();
        cimXml = new CimXml(SMALL);
    }

    private static String document(String content) {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#" xmlns:cim="http://iec.ch/TC57/CIM100#"
                  xmlns:md="http://iec.ch/TC57/61970-552/ModelDescription/1#"
                  xmlns:dm="http://iec.ch/TC57/61970-552/DifferenceModel/1#">%s</rdf:RDF>""".formatted(content);
    }

    /** A full model with one breaker. */
    public static String full(String id, String name, boolean open) {
        return document("""
                <md:FullModel rdf:about="urn:uuid:%s">
                  <md:Model.created>2026-12-24T08:00:00Z</md:Model.created>
                  <md:Model.modelingAuthoritySet>http://example.org/north</md:Model.modelingAuthoritySet>
                  <md:Model.profile>http://example.org/TestEquipment/1.0</md:Model.profile>
                </md:FullModel>
                <cim:Breaker rdf:ID="_%s">
                  <cim:IdentifiedObject.name>%s</cim:IdentifiedObject.name>
                  <cim:Switch.normalOpen>%s</cim:Switch.normalOpen>
                </cim:Breaker>""".formatted(id, B1, name, open));
    }

    /** A difference model that changes the name of the breaker and adds a second breaker. */
    public static String difference(String id, String supersedes, String oldName, String newName) {
        return document("""
                <dm:DifferenceModel rdf:about="urn:uuid:%s">
                  <md:Model.created>2026-12-24T09:00:00Z</md:Model.created>
                  <md:Model.Supersedes rdf:resource="urn:uuid:%s"/>
                  <md:Model.profile>http://example.org/TestEquipment/1.0</md:Model.profile>
                  <dm:reverseDifferences rdf:parseType="Statements">
                    <rdf:Description rdf:about="#_%s"><cim:IdentifiedObject.name>%s</cim:IdentifiedObject.name></rdf:Description>
                  </dm:reverseDifferences>
                  <dm:forwardDifferences rdf:parseType="Statements">
                    <rdf:Description rdf:about="#_%s"><cim:IdentifiedObject.name>%s</cim:IdentifiedObject.name></rdf:Description>
                    <cim:Breaker rdf:ID="_%s"><cim:Switch.normalOpen>true</cim:Switch.normalOpen></cim:Breaker>
                  </dm:forwardDifferences>
                </dm:DifferenceModel>""".formatted(id, supersedes, B1, oldName, B1, newName, B2));
    }

    private Importer.Reader reader() {
        return new Importer.Reader() {
            @Override
            public Graph read(UUID commit, Node graph) {
                return store.state(commit).graph(graph);
            }

            @Override
            public Map<String, Register.Entry> models(Collection<String> ids) {
                return register.models("test", ids);
            }

            @Override
            public List<Register.Entry> exchanged(Node graph) {
                return register.graphs("test", List.of(graph.getURI()));
            }

            @Override
            public Map<Node, WorkingData> data(UUID commit) {
                return workingData(store.state(commit));
            }

            @Override
            public boolean contains(UUID commit) {
                return store.contains(Selector.DEFAULT, commit);
            }

            @Override
            public boolean contains(UUID commit, UUID older) {
                return store.contains(new Selector(null, commit, null, null), older);
            }

            @Override
            public List<Commit> changesOf(Node graph, UUID since) {
                return store.history(Selector.DEFAULT, commit -> commit.graphs().contains(graph.getURI()), 100);
            }
        };
    }

    private static Map<Node, WorkingData> workingData(State state) {
        var data = new HashMap<Node, WorkingData>();
        ModelHeaders.parts(state).forEach(part -> data.put(part.model(), WorkingData.in(state, part).orElseThrow()));
        return data;
    }

    /** Import documents in one request, with the same steps as {@link CimXmlController}. The result is empty without a new model. */
    private Optional<Importer.Plan> load(Part.Target target, String... documents) {
        var models = Stream.of(documents).map(text -> cimXml.read(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)))).toList();
        var head = store.branches().get(Selector.MAIN);
        var state = store.state(head);
        var plan = new Importer(state, workingData(state), cimXml, reader(), target, Instant.now()).plan(models);
        for (var step : plan.beside()) {
            store.commit(Selector.MAIN, head, new NewCommit(step.commit(), null, true), INFO, s -> step.changes()).orElseThrow();
        }
        store.commit(Selector.MAIN, head, new NewCommit(plan.main().commit(), null, false), INFO, s -> plan.main().changes());
        register.add("test", plan.entries());
        return plan.main().changes().isEmpty() && plan.entries().isEmpty() ? Optional.empty() : Optional.of(plan);
    }

    private Optional<Importer.Plan> load(String... documents) {
        return load(Part.Target.DEFAULT, documents);
    }

    private void reset() {
        store = new VersionStore(new MemoryEventLogs().create("test"), Clock.systemUTC());
        register = new Register.Memory();
    }

    private static Part grid(String profile, String owner) {
        return new Part(Part.Kind.GRID, profile, owner, "");
    }

    private static final Part PART = grid("EQ", "example.org_north");

    private List<Part> parts() {
        return ModelHeaders.parts(store.state(Selector.DEFAULT));
    }

    private Graph part() {
        var state = store.state(Selector.DEFAULT);
        assertThat(state.graphNames()).containsExactlyInAnyOrder(PART.model(), PART.info());
        return state.graph(PART.model());
    }

    private Graph header() {
        return header(PART);
    }

    private Graph header(Part part) {
        return WorkingData.in(store.state(Selector.DEFAULT), part).orElseThrow().receivedHeader().orElseThrow();
    }

    private static final Node SUPERSEDES = CimHeaderForm.FULL_MODEL.previous();

    private static Graph graph(String turtle) {
        return RDFParser.fromString("PREFIX cim: <http://iec.ch/TC57/CIM100#> PREFIX : <urn:uuid:> " + turtle, Lang.TURTLE).toGraph();
    }

    private static boolean contains(Graph graph, String turtle) {
        return graph(turtle).stream().allMatch(graph::contains);
    }

    private static void assertCode(org.assertj.core.api.ThrowableAssert.ThrowingCallable action, Code code) {
        assertThatThrownBy(action).isInstanceOfSatisfying(VersionException.class, e -> assertThat(e.code()).isEqualTo(code));
    }

    // [utest->dsn~cimxml-reader~5]
    // [utest->dsn~full-model-import~5]
    @Test
    void importsAFullModelWithDatatypes() {
        load(full(M1, "Früh", false));
        assertThat(ModelHeaders.model(header())).contains(NodeFactory.createURI("urn:uuid:" + M1));
        assertThat(contains(part(), ":" + B1 + " a cim:Breaker ; cim:IdentifiedObject.name 'Früh' ; cim:Switch.normalOpen false")).isTrue();
        // The official SHACL rules for the header need this datatype.
        assertThat(header().find(Node.ANY, ModelHeaders.PROFILE, Node.ANY).toList())
                .singleElement().extracting(t -> t.getObject().getLiteralDatatype()).isEqualTo(XSDDatatype.XSDanyURI);
    }

    @Test
    void readsAndWritesTheOlderCimVersion() {
        var cim16 = "http://iec.ch/TC57/2013/CIM-schema-cim16#";
        load(full(M1, "a", false).replace("http://iec.ch/TC57/CIM100#", cim16));
        assertThat(part().contains(Node.ANY, NodeFactory.createURI(cim16 + "Switch.normalOpen"), Node.ANY)).isTrue();
        var text = write(out -> cimXml.writeFull(header(), part(), out));
        assertThat(text).contains("xmlns:cim=\"" + cim16);
        assertThat(load(text)).isEmpty();
    }

    // [utest->dsn~cimxml-reader~5]
    @Test
    void rejectsOtherDocuments() {
        for (var text : new String[] {"", "text", "<a/>", document(""), full(M1, "a", true).replace("</rdf:RDF>", "")}) {
            assertCode(() -> load(text), Code.INVALID);
        }
    }

    // [utest->dsn~cimxml-reader~5]
    @Test
    void doesNotReadOtherFiles() {
        var attack = full(M1, "&secret;", true).replace("<rdf:RDF",
                "<!DOCTYPE rdf:RDF [<!ENTITY secret SYSTEM \"file:///etc/hostname\">]><rdf:RDF");
        try {
            load(attack);
        } catch (VersionException e) {
            assertThat(e.code()).isEqualTo(Code.INVALID);
            return;
        }
        assertThat(part().find(Node.ANY, NodeFactory.createURI("http://iec.ch/TC57/CIM100#IdentifiedObject.name"), Node.ANY).toList())
                .allMatch(t -> t.getObject().getLiteralLexicalForm().isBlank() || t.getObject().getLiteralLexicalForm().contains("secret"));
    }

    // [utest->dsn~full-model-import~5]
    // [utest->dsn~logical-graph-names~6]
    @Test
    void aSecondFullModelIsTheNextVersionOfTheSamePart() {
        load(full(M1, "a", false));
        var commit = load(full(M2, "b", false)).orElseThrow();
        assertThat(contains(part(), ":" + B1 + " cim:IdentifiedObject.name 'b'")).isTrue();
        assertThat(contains(part(), ":" + B1 + " cim:IdentifiedObject.name 'a'")).isFalse();
        // Only the name is different.
        assertThat(commit.main().changes().graphs().get(PART.model()).additions()).hasSize(1);
        assertThat(load(full(M2, "b", false))).isEmpty();
        assertCode(() -> load(full(M2, "c", false)), Code.MODEL_CONFLICT);
    }

    private static final String IEC = "http://iec.ch/TC57/ns/CIM/";

    private static Part part(List<String> profiles, String time, Part.Kind kind) {
        return Part.of(CGMES, profiles, "http://example.org/model/North", time == null ? null : Part.parseTime(time), kind);
    }

    // [utest->dsn~logical-graph-names~6]
    // [utest->dsn~working-data~1]
    @Test
    void theHeaderGivesTheNameOfTheData() {
        assertThat(part(List.of(IEC + "ShortCircuit-EU/3.0", IEC + "Operation-EU/3.0", IEC + "CoreEquipment-EU/3.0"), null, null).key())
                .isEqualTo("EQ:example.org_model_North");
        var ssh = part(List.of(IEC + "SteadyStateHypothesis-EU/3.0"), "2026-01-01T01:30:00+01:00", null);
        assertThat(ssh.model()).hasToString("cgmes:model:SSH:example.org_model_North:20260101T003000Z");
        assertThat(ssh.info()).hasToString("cgmes:model-info:SSH:example.org_model_North:20260101T003000Z");
        assertThat(ssh.modelInContext()).hasToString("cgmes:model:SSH");
        assertThat(ssh.headerInContext()).hasToString("cgmes:header:SSH");
        assertThat(part(List.of(IEC + "Topology-EU/3.0"), "2026-01-01T00:00:00.5", null).time()).isEqualTo("20260101T000000.500000000Z");
        assertThat(Part.of(ssh.model())).contains(ssh);
        assertThat(Part.of(ssh.info())).contains(ssh);
        assertThat(Part.of(ssh.modelInContext())).isEmpty();
        assertThat(Part.of(NodeFactory.createURI("cgmes:schema:EQ"))).isEmpty();
        assertThat(List.of("cgmes:model:EQ", "cgmes:header:EQ", "cgmes:boundary-header:EQ", "cgmes:context")).allMatch(Part::isContextName);
        assertThat(List.of("cgmes:model:EQ:x", "cgmes:schema:EQ", "cgmes:model-info:EQ:x", "urn:x")).noneMatch(Part::isContextName);
        assertCode(() -> part(List.of(), null, null), Code.INVALID);
        assertCode(() -> part(List.of(IEC + "Topology-EU/3.0"), "yesterday", null), Code.INVALID);
        assertCode(() -> Part.of(CGMES, List.of(IEC + "CoreEquipment-EU/3.0"), null, null, null), Code.INVALID);
        // A different version of a profile, and a second profile that the dataset does not know.
        assertCode(() -> part(List.of(IEC + "CoreEquipment-EU/4.0"), null, null), Code.MODEL_CONFLICT);
        assertCode(() -> part(List.of(IEC + "CoreEquipment-EU/3.0", "http://example.org/More/1.0"), null, null), Code.MODEL_CONFLICT);
    }

    // [utest->dsn~logical-graph-names~6]
    @Test
    void theAuthorityBecomesAShortName() {
        assertThat(List.of("http://belgovia.bo/CGMES", " http://belgovia.bo/CGMES ", "urn:x:North", "A b/c#")).extracting(Part::owner)
                .containsExactly("belgovia.bo_CGMES", "belgovia.bo_CGMES", "x_North", "A_b_c");
        assertCode(() -> Part.owner("http://"), Code.INVALID);
    }

    // [utest->dsn~logical-graph-names~6]
    @Test
    void aBoundaryAndCommonDataHaveDifferentNamesThanAGrid() {
        var old = part(List.of(IEC + "EquipmentBoundary-EU/3.0"), null, null);
        assertThat(old.model()).hasToString("cgmes:boundary:EQ:example.org_model_North");
        assertThat(old.headerInContext()).hasToString("cgmes:boundary-header:EQ");
        // In the newest versions, a boundary has the same profile as a grid. Only the client knows the difference.
        assertThat(part(List.of(IEC + "CoreEquipment-EU/3.0"), null, Part.Kind.BOUNDARY)).isEqualTo(old);
        assertThat(Part.of(old.model())).contains(old);
        assertThat(Part.of(old.info())).contains(old);
        var common = part(List.of(IEC + "CoreEquipment-EU/3.0"), null, Part.Kind.parse("common"));
        assertThat(common.model()).hasToString("cgmes:common:EQ:example.org_model_North");
        assertThat(common.modelInContext()).hasToString("cgmes:common:EQ");
        assertThat(Part.of(common.info())).contains(common);
        assertThat(Part.Kind.parse(null)).isNull();
        assertCode(() -> Part.Kind.parse("Common"), Code.INVALID);
    }

    // [utest->dsn~logical-graph-names~6]
    // [utest->dsn~working-data~1]
    @Test
    void eachPurposeAuthorityAndTimeHasItsOwnData() {
        load(full(M1, "a", true));
        load(new Part.Target(null, Part.Kind.BOUNDARY), full(M2, "b", true).replace("http://example.org/north", "http://example.org/border"));
        load(full(M3, "c", true).replace("http://example.org/north", "http://example.org/south"));
        var time = "<md:Model.scenarioTime>2026-01-01T00:00:00Z</md:Model.scenarioTime></md:FullModel>";
        load(full(M4, "d", true).replace("</md:FullModel>", time));
        assertThat(parts()).containsExactlyInAnyOrder(PART, new Part(Part.Kind.BOUNDARY, "EQ", "example.org_border", ""), grid("EQ", "example.org_south"),
                new Part(Part.Kind.GRID, "EQ", "example.org_north", "20260101T000000Z"));
        assertThat(contains(store.state(Selector.DEFAULT).graph(PART.model()), ":" + B1 + " cim:IdentifiedObject.name 'a'")).isTrue();
        // The short names of these two authorities are equal.
        assertCode(() -> load(full("55555555-5555-4555-8555-555555555555", "e", true).replace("example.org/north", "example.org_north")), Code.MODEL_CONFLICT);
    }

    // [utest->dsn~full-model-import~5]
    @Test
    void theClientGivesAnAuthorityThatTheHeaderDoesNotContain() {
        var model = full(M1, "a", true).replaceAll("<md:Model.modelingAuthoritySet>.*</md:Model.modelingAuthoritySet>", "");
        assertCode(() -> load(model), Code.INVALID);
        load(new Part.Target("http://example.org/north", null), model);
        assertThat(WorkingData.in(store.state(Selector.DEFAULT), PART).orElseThrow().authority()).isEqualTo("http://example.org/north");
        assertThat(header().contains(Node.ANY, ModelHeaders.AUTHORITY, Node.ANY)).isFalse();
    }

    private WorkingData data() {
        return WorkingData.in(store.state(Selector.DEFAULT), PART).orElseThrow();
    }

    private static String version(String id, String name, int version, String... supersedes) {
        var more = new StringBuilder("<md:Model.version>" + version + "</md:Model.version>");
        for (var other : supersedes) {
            more.append("<md:Model.Supersedes rdf:resource=\"urn:uuid:").append(other).append("\"/>");
        }
        return full(id, name, false).replace("</md:FullModel>", more + "</md:FullModel>");
    }

    private void edit(String name) {
        var id = Uuid7.create(Instant.now());
        store.commit(Selector.MAIN, null, new NewCommit(id, null, false), INFO, state -> {
            var changes = Changes.replace(state, PART.model(), graph(":" + B1 + " a cim:Breaker ; cim:IdentifiedObject.name '" + name + "'"));
            ModelHeaders.update(state, changes, id, List.of());
            return changes;
        });
    }

    // [utest->dsn~model-import~5]
    @Test
    void theNewestVersionOfAnArchiveGoesToTheBranch() {
        var plan = load(version(M3, "c", 3, M2), version(M1, "a", 1), version(M2, "b", 2, M1)).orElseThrow();
        assertThat(plan.beside()).hasSize(2);
        assertThat(data().imported()).isEqualTo("urn:uuid:" + M3);
        assertThat(store.history(Selector.DEFAULT, commit -> true, 10)).hasSize(2);
        // The register finds the content of each version.
        for (var item : Map.of(M1, "a", M2, "b", M3, "c").entrySet()) {
            var entry = register.models("test", List.of("urn:uuid:" + item.getKey())).get("urn:uuid:" + item.getKey());
            assertThat(contains(store.state(entry.revision()).graph(PART.model()), ":" + B1 + " cim:IdentifiedObject.name '" + item.getValue() + "'")).isTrue();
        }
    }

    // [utest->dsn~model-import~5]
    @Test
    void anOlderModelDoesNotReplaceTheNewerData() {
        load(version(M2, "b", 2));
        var plan = load(version(M1, "a", 1)).orElseThrow();
        assertThat(plan.main().changes().isEmpty()).isTrue();
        assertThat(data().imported()).isEqualTo("urn:uuid:" + M2);
        // Its content is available for a difference model.
        load(difference(M3, M1, "a", "c").replace("<md:Model.Supersedes", "<md:Model.version>3</md:Model.version><md:Model.Supersedes"));
        assertThat(contains(part(), ":" + B1 + " cim:IdentifiedObject.name 'c'")).isTrue();
    }

    // [utest->dsn~model-import~5]
    @Test
    void anImportReplacesTheChangesOfAPerson() {
        load(full(M1, "a", false));
        edit("x");
        load(difference(M2, M1, "a", "b"));
        assertThat(contains(part(), ":" + B1 + " cim:IdentifiedObject.name 'b'")).isTrue();
        assertThat(contains(part(), ":" + B1 + " cim:IdentifiedObject.name 'x'")).isFalse();
        edit("y");
        load(full(M3, "c", false));
        assertThat(contains(part(), ":" + B1 + " cim:IdentifiedObject.name 'c'")).isTrue();
        assertThat(contains(part(), ":" + B1 + " cim:IdentifiedObject.name 'y'")).isFalse();
    }

    // [utest->dsn~model-import~5]
    // [utest->dsn~model-register~3]
    @Test
    void aKnownModelDoesNotDeleteTheChangesOfAPerson() {
        load(full(M1, "a", false));
        edit("x");
        assertThat(load(full(M1, "a", false))).isEmpty();
        assertThat(contains(part(), ":" + B1 + " cim:IdentifiedObject.name 'x'")).isTrue();
        assertCode(() -> load(full(M1, "x", false)), Code.MODEL_CONFLICT);
    }

    // [utest->dsn~model-import~5]
    // [utest->dsn~working-data~1]
    @Test
    void theLinksReferToTheCommitsOfTheDependencies() {
        var south = full(M2, "b", false).replace("example.org/north", "example.org/south")
                .replace("</md:FullModel>", "<md:Model.DependentOn rdf:resource=\"urn:uuid:" + M1 + "\"/></md:FullModel>");
        var part = grid("EQ", "example.org_south");
        load(south);
        assertThat(WorkingData.in(store.state(Selector.DEFAULT), part).orElseThrow().missing()).containsExactly("urn:uuid:" + M1);
        reset();
        var plan = load(south, full(M1, "a", false)).orElseThrow();
        var data = WorkingData.in(store.state(Selector.DEFAULT), part).orElseThrow();
        assertThat(data.missing()).isEmpty();
        assertThat(data.links()).containsExactly(new WorkingData.Link(PART.model(), plan.main().commit()));
        assertThat(plan.data()).containsExactlyInAnyOrder(PART.model(), part.model());
    }

    // [utest->dsn~difference-model-import~10]
    @Test
    void appliesADifferenceModel() {
        load(full(M1, "a", false));
        load(difference(M2, M1, "a", "b"));
        assertThat(ModelHeaders.model(header())).contains(NodeFactory.createURI("urn:uuid:" + M2));
        assertThat(contains(part(), ":" + B1 + " cim:IdentifiedObject.name 'b' . :" + B2 + " a cim:Breaker ; cim:Switch.normalOpen true")).isTrue();
        assertThat(contains(part(), ":" + B1 + " cim:IdentifiedObject.name 'a'")).isFalse();
        // The authority comes from the previous version.
        assertThat(header().find(Node.ANY, ModelHeaders.AUTHORITY, Node.ANY).toList()).hasSize(1);
        assertThat(header().find(Node.ANY, CimHeaderForm.FULL_MODEL.created(), Node.ANY).toList()).hasSize(1);
    }

    /** The datatypes come from the schemas, also if the difference model does not name its profile. */
    // [utest->dsn~difference-model-import~10]
    @Test
    void aDifferenceModelCanOmitTheProfile() {
        load(full(M1, "a", true));
        load(difference(M2, M1, "a", "b").replaceAll("<md:Model.profile>.*?</md:Model.profile>", "")
                .replaceFirst("</cim:IdentifiedObject.name></rdf:Description>", "</cim:IdentifiedObject.name><cim:Switch.normalOpen>true</cim:Switch.normalOpen></rdf:Description>"));
        assertThat(contains(part(), ":" + B1 + " cim:IdentifiedObject.name 'b'")).isTrue();
        assertThat(contains(part(), ":" + B1 + " cim:Switch.normalOpen true")).isFalse();
    }

    // [utest->dsn~difference-model-import~10]
    @Test
    void rejectsADifferenceModelThatDoesNotFit() {
        assertCode(() -> load(difference(M2, M1, "a", "b")), Code.MODEL_CONFLICT);
        load(full(M1, "a", false));
        assertCode(() -> load(difference(M2, M2, "a", "b")), Code.MODEL_CONFLICT);
        assertCode(() -> load(difference(M2, M1, "x", "b")), Code.MODEL_CONFLICT);
    }

    // [utest->dsn~difference-model-import~10]
    @Test
    void theChangesOfTwoDifferencesDoNotDisappear() {
        var other = "33333333-3333-4333-8333-333333333333";
        load(full(M1, "a", false));
        var first = store.branches().get(Selector.MAIN);
        load(difference(M2, M1, "a", "b"));
        var problem = catchThrowableOfType(VersionException.class, () -> load(difference(other, M1, "a", "c")));
        assertThat(problem.code()).isEqualTo(Code.MODEL_CONFLICT);
        // A client can make a branch there and merge it.
        assertThat(problem.start()).isEqualTo(first);
        assertThat(contains(part(), ":" + B1 + " cim:IdentifiedObject.name 'b'")).isTrue();
        // The next version of the same source starts from the present version.
        load(difference(other, M2, "b", "c").replace("_" + B2, "_" + other));
        assertThat(contains(part(), ":" + B1 + " cim:IdentifiedObject.name 'c'")).isTrue();
        // A complete model replaces everything.
        load(full("44444444-4444-4444-8444-444444444444", "d", true));
        assertThat(contains(part(), ":" + B1 + " cim:IdentifiedObject.name 'd'")).isTrue();
    }

    private String write(java.util.function.Consumer<java.io.OutputStream> writer) {
        var out = new ByteArrayOutputStream();
        writer.accept(out);
        return out.toString(StandardCharsets.UTF_8);
    }

    // [utest->dsn~cimxml-writer~5]
    @Test
    void anExportedModelGivesTheSameContentAgain() throws IOException {
        load(full(M1, "&lt;ä &amp; \"b\"&gt;", false));
        var expected = part();
        for (var writer : new CimXml[] {cimXml, new CimXml(Schemas.EMPTY)}) {
            var text = write(out -> writer.writeFull(header(), expected, out));
            assertThat(load(text)).as(text).isEmpty();
        }
        assertThat(write(out -> cimXml.writeFull(header(), expected, out))).contains("rdf:ID=\"_" + B1).contains("md:FullModel rdf:about=\"urn:uuid:" + M1);
        assertCode(() -> cimXml.writeFull(graph(":a :b :c"), graph(""), java.io.OutputStream.nullOutputStream()), Code.INVALID);
    }

    // [utest->dsn~difference-model-export~5]
    @Test
    void anExportedDifferenceGivesTheNextVersion() throws IOException {
        load(full(M1, "a", false));
        var first = part();
        var firstHeader = header();
        load(full(M2, "b", true));
        var second = part();
        var secondHeader = header();
        var text = write(out -> cimXml.writeDifference(firstHeader, first, secondHeader, second, out));
        // Other tools expect these forms.
        assertThat(text).contains("<md:Model.Supersedes rdf:resource=\"urn:uuid:" + M1 + "\"/>",
                "<md:Model.profile>http://example.org/TestEquipment/1.0</md:Model.profile>",
                "<md:Model.modelingAuthoritySet>http://example.org/north</md:Model.modelingAuthoritySet>");
        reset();
        load(full(M1, "a", false));
        load(text);
        var expected = org.apache.jena.graph.GraphMemFactory.createDefaultGraphSameTerm();
        secondHeader.find().forEach(expected::add);
        expected.add(NodeFactory.createURI("urn:uuid:" + M2), SUPERSEDES, NodeFactory.createURI("urn:uuid:" + M1));
        assertThat(header().isIsomorphicWith(expected)).as(text).isTrue();
        assertThat(part().isIsomorphicWith(second)).as(text).isTrue();
        assertCode(() -> cimXml.writeDifference(secondHeader, second, secondHeader, second, java.io.OutputStream.nullOutputStream()), Code.INVALID);
    }

    // [utest->dsn~cimxml-reader~5]
    @Test
    void identifiersThatAreNoUuidsSurviveAnExport() {
        load(full(M1, "a", false).replace(B1, "breaker1"));
        assertThat(part().contains(NodeFactory.createURI("urn:uuid:breaker1"), Node.ANY, Node.ANY)).isTrue();
        assertThat(load(write(out -> cimXml.writeFull(header(), part(), out)))).isEmpty();
        assertCode(() -> load(full(M2, "a", false).replace("_" + B1, "breaker1")), Code.INVALID);
    }

    // [utest->dsn~cimxml-writer~5]
    @Test
    void anExportNeverLosesAStatement() {
        load(full(M1, "a", false));
        for (var extra : new String[] {":x cim:IdentifiedObject.name 'untyped' .", ":x a cim:Breaker ; cim:IdentifiedObject.name 'a'@en .",
                "[] a cim:Breaker .", ":x a cim:Breaker ; cim:a [] .", ":x a <urn:foo:p> .", ":x a cim:Breaker ; cim:IdentifiedObject.name '\\u0001' ."}) {
            var changed = GraphMemFactory.createDefaultGraphSameTerm();
            part().find().forEach(changed::add);
            graph(extra).find().forEach(changed::add);
            assertCode(() -> cimXml.writeFull(header(), changed, java.io.OutputStream.nullOutputStream()), Code.INVALID);
        }
    }

    // [utest->dsn~cimxml-writer~5]
    @Test
    void anExportNeverLosesAStatementOfTheHeader() {
        load(full(M1, "a", false));
        var model = "<urn:uuid:" + M1 + "> <http://iec.ch/TC57/61970-552/ModelDescription/1#Model.description> ";
        cimXml.writeFull(with(header(), model + "'text' ."), part(), java.io.OutputStream.nullOutputStream());
        for (var extra : new String[] {":x a cim:Breaker .", model + "'a'@en .", model + "[] .", model + "'\\u0001' .", "<urn:uuid:" + M1 + "> <urn:x:> 1 ."}) {
            assertThatThrownBy(() -> cimXml.writeFull(with(header(), extra), part(), java.io.OutputStream.nullOutputStream())).as(extra)
                    .isInstanceOfSatisfying(VersionException.class, e -> assertThat(e.code()).isEqualTo(Code.INVALID));
        }
        // A statement about the model in the wrong graph would disappear also.
        assertCode(() -> cimXml.writeFull(header(), with(part(), model + "'text' ."), java.io.OutputStream.nullOutputStream()), Code.INVALID);
    }

    private static Graph with(Graph graph, String turtle) {
        var changed = GraphMemFactory.createDefaultGraphSameTerm();
        graph.find().forEach(changed::add);
        graph(turtle).find().forEach(changed::add);
        return changed;
    }

    // [utest->dsn~difference-model-export~5]
    @Test
    void aDifferenceModelCannotContainEachChange() {
        load(full(M1, "a", false));
        var before = header();
        var out = java.io.OutputStream.nullOutputStream();
        assertCode(() -> cimXml.writeDifference(before, part(), before, part(), out), Code.INVALID);
        load(full(M2, "b", false));
        cimXml.writeDifference(before, part(), header(), with(part(), ":x a cim:Breaker ."), out);
        // The receiver could not find a blank node of its own model.
        assertCode(() -> cimXml.writeDifference(before, part(), header(), with(part(), ":" + B1 + " cim:a [ a cim:StreetAddress ] ."), out), Code.INVALID);
    }

    // [utest->dsn~cimxml-reader~5]
    @Test
    void anImportWithoutSchemasTellsTheReason() {
        cimXml = new CimXml(Schemas.EMPTY);
        assertThatThrownBy(() -> load(full(M1, "a", false))).isInstanceOf(VersionException.class).hasMessageContaining("schema");
        assertThat(store.branches()).containsOnlyKeys(Selector.MAIN);
        assertThat(store.state(Selector.DEFAULT).graphNames()).isEmpty();
    }

    // [utest->dsn~difference-model-import~10]
    @Test
    void aDifferenceModelNeedsItsOwnIri() {
        load(full(M1, "a", false));
        assertCode(() -> load(difference(M1, M1, "a", "b")), Code.MODEL_CONFLICT);
    }

    // [utest->dsn~cimxml-writer~5]
    @Test
    void aCompoundSurvivesAnExport() {
        var document = full(M1, "a", false).replace("</cim:Breaker>", """
                <cim:IdentifiedObject.address><cim:StreetAddress><cim:StreetAddress.town>x&#13;&#10;y</cim:StreetAddress.town></cim:StreetAddress></cim:IdentifiedObject.address>
                </cim:Breaker>""");
        load(document);
        assertThat(part().stream().filter(t -> t.getSubject().isBlank())).hasSize(2);
        assertThat(load(write(out -> cimXml.writeFull(header(), part(), out)))).isEmpty();
        assertCode(() -> load(document.replace("&#10;y", "&#10;z")), Code.MODEL_CONFLICT);
    }

    // [utest->dsn~difference-model-import~10]
    // [utest->dsn~full-model-import~5]
    @Test
    void aModelCanHaveAnIdentifierThatIsNoUuid() {
        load(full("m1", "a", false).replace("urn:uuid:m1", "#_m1"));
        assertThat(ModelHeaders.model(header())).contains(NodeFactory.createURI("urn:uuid:m1"));
        assertCode(() -> load(full("m1", "b", false).replace("urn:uuid:m1", "#_m1")), Code.MODEL_CONFLICT);
        load(difference("m2", "m1", "a", "b").replace("urn:uuid:m", "#_m"));
        assertThat(ModelHeaders.model(header())).contains(NodeFactory.createURI("urn:uuid:m2"));
        assertThat(header().contains(NodeFactory.createURI("urn:uuid:m2"), SUPERSEDES, NodeFactory.createURI("urn:uuid:m1"))).isTrue();
        assertThat(load(write(out -> cimXml.writeFull(header(), part(), out)))).isEmpty();
    }

    // [utest->dsn~cimxml-reader~5]
    @Test
    void reportsAnIncompleteDocument() {
        var document = full(M1, "a", false);
        for (int length = 1; length < document.length() - 5; length += 37) {
            var part = document.substring(0, length);
            assertCode(() -> load(part), Code.INVALID);
        }
    }

    private static final String DATASET_PREFIXES = """
            <rdf:RDF xmlns:dcat="http://www.w3.org/ns/dcat#" xmlns:dcatcim="https://cim4.eu/ns/dcatcim#"
              xmlns:dcterms="http://purl.org/dc/terms/" xmlns:prov="http://www.w3.org/ns/prov#\"""";

    private static String datasetHeader(String id, String keyword, String more) {
        return """
                  <dcterms:conformsTo rdf:resource="http://iec.ch/TC57/CIM100#"/>
                  <dcterms:description xml:lang="en">A border</dcterms:description>
                  <dcterms:identifier>%s</dcterms:identifier>
                  <dcat:isVersionOf rdf:resource="http://example.org/border"/>
                  <dcat:keyword>%s</dcat:keyword>
                  <dcat:startDate>2026-01-01T00:00:00Z</dcat:startDate>
                  <dcat:version>1.0.0</dcat:version>
                  <prov:generatedAtTime>2026-12-24T08:00:00Z</prov:generatedAtTime>%s""".formatted(id, keyword, more);
    }

    /** The same breaker as in {@link #full}, but with the header of the newer specification. */
    static String dataset(String id, String keyword, String name) {
        return full(id, name, false).replace("<rdf:RDF", DATASET_PREFIXES)
                .replaceFirst("(?s)<md:FullModel(.*?)>.*?</md:FullModel>",
                        "<dcat:Dataset$1>" + datasetHeader(id, keyword, "") + "</dcat:Dataset>");
    }

    private static String differenceSet(String id, String previous, String oldName, String newName) {
        return difference(id, previous, oldName, newName).replace("<rdf:RDF", DATASET_PREFIXES)
                .replaceFirst("(?s)<md:Model.created>.*?<dm:", """
                        <dcterms:identifier>%s</dcterms:identifier><dcat:version>1.1.0</dcat:version>
                        <dcat:previousVersion rdf:resource="urn:uuid:%s"/><dm:""".formatted(id, previous))
                .replace("dm:DifferenceModel", "dcatcim:DifferenceSet").replaceAll("(</?)dm:", "$1dcatcim:");
    }

    private static final Part BOUNDARY = new Part(Part.Kind.BOUNDARY, "EQ", "example.org_border", "20260101T000000Z");

    private Graph graphOf(Node name) {
        return store.state(Selector.DEFAULT).graph(name);
    }

    private static Graph dataset(String turtle) {
        return graph("PREFIX dcat: <http://www.w3.org/ns/dcat#> PREFIX dcterms: <http://purl.org/dc/terms/> PREFIX prov: <http://www.w3.org/ns/prov#> "
                + "PREFIX xsd: <http://www.w3.org/2001/XMLSchema#> " + turtle);
    }

    // [utest->dsn~header-forms~1]
    // [utest->dsn~cimxml-reader~5]
    // [utest->dsn~logical-graph-names~6]
    @Test
    void readsABoundaryWithTheNewHeader() {
        load(dataset(M1, "BD", "a"));
        assertThat(parts()).containsExactly(BOUNDARY);
        // The header refers to no profile. The datatypes are correct nevertheless.
        assertThat(contains(graphOf(BOUNDARY.model()), ":" + B1 + " a cim:Breaker ; cim:Switch.normalOpen false")).isTrue();
        assertThat(dataset(":" + M1 + " a dcat:Dataset ; dcterms:description 'A border'@en ; dcat:version '1.0.0' ;"
                + " dcat:startDate '2026-01-01T00:00:00Z'^^xsd:dateTimeStamp ; prov:generatedAtTime '2026-12-24T08:00:00Z'^^xsd:dateTimeStamp")
                .stream().allMatch(header(BOUNDARY)::contains)).isTrue();
        assertThat(load(dataset(M1, "BD", "a"))).isEmpty();
        assertCode(() -> load(dataset(M1, "BD", "b")), Code.MODEL_CONFLICT);
        // The next version replaces the boundary. A different boundary gets its own graphs.
        assertThat(load(dataset(M2, "BD", "b"))).isPresent();
        assertThat(parts()).containsExactly(BOUNDARY);
        load(dataset(M3, "BD", "b").replace("example.org/border", "example.org/other"));
        assertThat(parts()).containsExactly(BOUNDARY, new Part(Part.Kind.BOUNDARY, "EQ", "example.org_other", BOUNDARY.time()));
    }

    private static Part datasetPart(List<String> conformsTo, List<String> keywords, Part.Kind kind) {
        return Part.ofDataset(ALL, conformsTo, keywords, "http://example.org/border", null, kind);
    }

    // [utest->dsn~logical-graph-names~6]
    @Test
    void theKeywordTellsThePurposeOfADataset() {
        var cim = "http://iec.ch/TC57/CIM100#";
        var ap = "https://ap.cim4.eu/";
        assertThat(datasetPart(List.of(cim), List.of("CD"), null).modelInContext()).hasToString("cgmes:common:EQ");
        assertThat(datasetPart(List.of(cim, ap + "Topology/3.0"), List.of("BD"), null).modelInContext()).hasToString("cgmes:boundary:TP");
        // The files use the address of the profile, and not the address of its vocabulary.
        assertThat(datasetPart(List.of(cim, ap + "RemedialAction/2.5"), List.of("Other"), null).modelInContext()).hasToString("cgmes:model:RA");
        assertThat(datasetPart(List.of(cim), List.of("RA"), null).modelInContext()).hasToString("cgmes:model:RA");
        // The parameter of the client is more important than the keyword.
        assertThat(datasetPart(List.of(ap + "CoreEquipment/3.0"), List.of("BD"), Part.Kind.GRID).modelInContext()).hasToString("cgmes:model:EQ");
        assertThat(datasetPart(List.of(cim), List.of(), Part.Kind.BOUNDARY).key()).isEqualTo("EQ:example.org_border");
        assertCode(() -> datasetPart(List.of(cim, "https://example.org/other"), List.of(), null), Code.MODEL_CONFLICT);
        assertCode(() -> datasetPart(List.of(cim, ap + "RemedialAction/2.3"), List.of("RA"), null), Code.MODEL_CONFLICT);
        assertCode(() -> datasetPart(List.of(cim), List.of("XY"), null), Code.MODEL_CONFLICT);
    }

    // [utest->dsn~header-forms~1]
    // [utest->dsn~cimxml-writer~5]
    @Test
    void aDatasetSurvivesAnExport() {
        load(dataset(M1, "BD", "a").replace("<cim:IdentifiedObject.name>", "<cim:IdentifiedObject.name xml:lang=\"en\">").replace("</dcat:Dataset>",
                "<dcterms:temporal><dcterms:PeriodOfTime><dcterms:title>x</dcterms:title></dcterms:PeriodOfTime></dcterms:temporal></dcat:Dataset>"));
        assertThat(header(BOUNDARY).stream().filter(t -> t.getSubject().isBlank())).hasSize(2);
        var text = write(out -> cimXml.writeFull(header(BOUNDARY), graphOf(BOUNDARY.model()), out));
        assertThat(contains(graphOf(BOUNDARY.model()), ":" + B1 + " cim:IdentifiedObject.name 'a'@en")).isTrue();
        assertThat(text).contains("<dcat:Dataset rdf:about=\"urn:uuid:" + M1, "xml:lang=\"en\"").doesNotContain("FullModel", "xmlns:md");
        assertThat(load(text)).as(text).isEmpty();
    }

    // [utest->dsn~header-forms~1]
    // [utest->dsn~difference-model-import~10]
    // [utest->dsn~difference-model-export~5]
    @Test
    void appliesAndWritesADifferenceSet() {
        load(dataset(M1, "BD", "a"));
        var first = store.state(Selector.DEFAULT);
        var firstHeader = header(BOUNDARY);
        load(differenceSet(M2, M1, "a", "b"));
        var second = store.state(Selector.DEFAULT);
        var secondHeader = header(BOUNDARY);
        assertThat(contains(graphOf(BOUNDARY.model()), ":" + B1 + " cim:IdentifiedObject.name 'b' . :" + B2 + " cim:Switch.normalOpen true")).isTrue();
        // The keyword and the series come from the previous version.
        assertThat(dataset(":" + M2 + " a dcat:Dataset ; dcat:previousVersion :" + M1 + " ; dcat:keyword 'BD' ; dcat:version '1.1.0' ;"
                + " dcat:isVersionOf <http://example.org/border>").stream().allMatch(header(BOUNDARY)::contains)).isTrue();

        var text = write(out -> cimXml.writeDifference(firstHeader, first.graph(BOUNDARY.model()),
                secondHeader, second.graph(BOUNDARY.model()), out));
        assertThat(text).contains("<dcatcim:DifferenceSet", "<dcatcim:forwardDifferences", "<dcat:previousVersion rdf:resource=\"urn:uuid:" + M1);
        reset();
        load(dataset(M1, "BD", "a"));
        load(text);
        assertThat(header(BOUNDARY).isIsomorphicWith(secondHeader)).as(text).isTrue();
        assertThat(graphOf(BOUNDARY.model()).isIsomorphicWith(second.graph(BOUNDARY.model()))).as(text).isTrue();
    }
}
