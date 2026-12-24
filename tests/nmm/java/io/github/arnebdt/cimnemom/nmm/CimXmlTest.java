package io.github.arnebdt.cimnemom.nmm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.store.VersionStore;
import io.github.arnebdt.cimnemom.store.log.MemoryEventLogs;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

public class CimXmlTest {

    public static final String M1 = "11111111-1111-4111-8111-111111111111";
    public static final String M2 = "22222222-2222-4222-8222-222222222222";
    private static final String B1 = "b1111111-1111-4111-8111-111111111111";
    private static final String B2 = "b2222222-2222-4222-8222-222222222222";
    private static final Commit.Info INFO = new Commit.Info("Ada", "import");

    private static final Schemas SMALL = SchemasTest.read("small");
    private static final Schemas CGMES = SchemasTest.read("cgmes-3.0");

    private static final Schemas ALL = CGMES.with(SchemasTest.read("ncp-2.5.0").profiles());

    private VersionStore store;
    private CimXml cimXml;

    @BeforeEach
    void open() {
        store = new VersionStore(new MemoryEventLogs().create("test"), Clock.systemUTC());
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

    private Optional<Commit> load(String document) {
        var model = cimXml.read(new ByteArrayInputStream(document.getBytes(StandardCharsets.UTF_8)));
        return store.commit(Selector.MAIN, null, INFO, state -> cimXml.changes(state, model, Part.Target.DEFAULT));
    }

    private static final Part PART = new Part("EQ");

    private Graph part() {
        var state = store.state(Selector.DEFAULT);
        assertThat(state.graphNames()).containsExactlyInAnyOrder(PART.model(), PART.header());
        return state.graph(PART.model());
    }

    private Graph header() {
        return store.state(Selector.DEFAULT).graph(PART.header());
    }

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
    // [utest->dsn~full-model-import~4]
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

    // [utest->dsn~full-model-import~4]
    // [utest->dsn~logical-graph-names~5]
    @Test
    void aSecondFullModelIsTheNextVersionOfTheSamePart() {
        load(full(M1, "a", false));
        var commit = load(full(M2, "b", false)).orElseThrow();
        assertThat(contains(part(), ":" + B1 + " cim:IdentifiedObject.name 'b'")).isTrue();
        assertThat(contains(part(), ":" + B1 + " cim:IdentifiedObject.name 'a'")).isFalse();
        // Only the name and the IRI of the model are different: 4 header statements and 1 name.
        assertThat(commit.additions()).isEqualTo(5);
        assertThat(load(full(M2, "b", false))).isEmpty();
        assertCode(() -> load(full(M2, "c", false)), Code.MODEL_CONFLICT);
    }

    private static Part part(List<String> profiles, String grid, Part.Kind kind) {
        return Part.of(CGMES, profiles, List.of("http://example.org/model/North_BD"), new Part.Target(grid, kind));
    }

    private static final String IEC = "http://iec.ch/TC57/ns/CIM/";

    // [utest->dsn~logical-graph-names~5]
    @Test
    void theSchemaGivesTheNameOfThePart() {
        assertThat(part(List.of(IEC + "ShortCircuit-EU/3.0", IEC + "Operation-EU/3.0", IEC + "CoreEquipment-EU/3.0"), null, null).key()).isEqualTo("EQ");
        assertThat(part(List.of(IEC + "SteadyStateHypothesis-EU/3.0"), null, null).key()).isEqualTo("SSH");
        assertThat(Part.of(NodeFactory.createURI("cgmes:header:EQ:North"))).contains(new Part("EQ:North"));
        assertThat(Part.of(NodeFactory.createURI("cgmes:schema:EQ"))).isEmpty();
        assertCode(() -> part(List.of(), null, null), Code.INVALID);
        assertCode(() -> part(List.of(IEC + "CoreEquipment-EU/3.0"), "a:b", null), Code.INVALID);
        // A different version of a profile, and a second profile that the dataset does not know.
        assertCode(() -> part(List.of(IEC + "CoreEquipment-EU/4.0"), null, null), Code.MODEL_CONFLICT);
        assertCode(() -> part(List.of(IEC + "CoreEquipment-EU/3.0", "http://example.org/More/1.0"), null, null), Code.MODEL_CONFLICT);
    }

    // [utest->dsn~logical-graph-names~5]
    @Test
    void aBoundaryHasDifferentNamesThanAGrid() {
        var old = part(List.of(IEC + "EquipmentBoundary-EU/3.0"), "North", null);
        assertThat(old.model()).hasToString("cgmes:boundary:EQ:North");
        assertThat(old.header()).hasToString("cgmes:boundary-header:EQ:North");
        // In the newest versions, a boundary has the same profile as a grid. Only the client knows the difference.
        assertThat(part(List.of(IEC + "CoreEquipment-EU/3.0"), "North", Part.Kind.BOUNDARY)).isEqualTo(old);
        assertThat(Part.of(old.model())).contains(old);
        assertThat(Part.of(old.header())).contains(old);
        // Without a name from the client, the header gives the name.
        assertThat(part(List.of(IEC + "EquipmentBoundary-EU/3.0"), null, null).model()).hasToString("cgmes:boundary:EQ:North_BD");
        assertCode(() -> Part.of(CGMES, List.of(IEC + "EquipmentBoundary-EU/3.0"), List.of(), Part.Target.DEFAULT), Code.INVALID);
    }

    // [utest->dsn~logical-graph-names~5]
    @Test
    void commonDataHasDifferentNamesThanAGrid() {
        var common = part(List.of(IEC + "CoreEquipment-EU/3.0"), null, Part.Kind.parse("common"));
        assertThat(common.model()).hasToString("cgmes:common:EQ");
        assertThat(common.header()).hasToString("cgmes:common-header:EQ");
        assertThat(Part.of(common.model())).contains(common);
        assertThat(Part.of(common.header())).contains(common);
        assertThat(Part.Kind.parse(null)).isNull();
        assertCode(() -> Part.Kind.parse("Common"), Code.INVALID);
    }

    // [utest->dsn~logical-graph-names~5]
    @Test
    void aBoundaryDoesNotReplaceTheGrid() {
        load(full(M1, "a", true));
        var boundary = full(M2, "b", true).replace("http://example.org/north", "http://example.org/border");
        var model = cimXml.read(new ByteArrayInputStream(boundary.getBytes(StandardCharsets.UTF_8)));
        store.commit(Selector.MAIN, null, INFO, state -> cimXml.changes(state, model, new Part.Target(null, Part.Kind.BOUNDARY)));
        assertThat(Part.all(store.state(Selector.DEFAULT))).containsExactlyInAnyOrder(PART, new Part("EQ:border", Part.Kind.BOUNDARY));
        assertThat(contains(store.state(Selector.DEFAULT).graph(PART.model()), ":" + B1 + " cim:IdentifiedObject.name 'a'")).isTrue();
    }

    // [utest->dsn~logical-graph-names~5]
    @Test
    void aSecondGridNeedsItsOwnName() {
        load(full(M1, "a", true));
        var south = full(M2, "b", true).replace("http://example.org/north", "http://example.org/south");
        assertCode(() -> load(south), Code.MODEL_CONFLICT);
        var model = cimXml.read(new ByteArrayInputStream(south.getBytes(StandardCharsets.UTF_8)));
        store.commit(Selector.MAIN, null, INFO, state -> cimXml.changes(state, model, new Part.Target("South", null)));
        assertThat(Part.all(store.state(Selector.DEFAULT))).containsExactly(PART, new Part("EQ:South"));
    }

    // [utest->dsn~difference-model-import~4]
    @Test
    void appliesADifferenceModel() {
        load(full(M1, "a", false));
        load(difference(M2, M1, "a", "b"));
        assertThat(ModelHeaders.model(header())).contains(NodeFactory.createURI("urn:uuid:" + M2));
        assertThat(contains(part(), ":" + B1 + " cim:IdentifiedObject.name 'b' . :" + B2 + " a cim:Breaker ; cim:Switch.normalOpen true")).isTrue();
        assertThat(contains(part(), ":" + B1 + " cim:IdentifiedObject.name 'a'")).isFalse();
        // The authority comes from the previous version.
        assertThat(header().find(Node.ANY, ModelHeaders.AUTHORITY, Node.ANY).toList()).hasSize(1);
        assertThat(header().find(Node.ANY, ModelHeaders.CREATED, Node.ANY).toList()).hasSize(1);
    }

    // [utest->dsn~difference-model-import~4]
    @Test
    void rejectsADifferenceModelThatDoesNotFit() {
        assertCode(() -> load(difference(M2, M1, "a", "b")), Code.MODEL_CONFLICT);
        load(full(M1, "a", false));
        assertCode(() -> load(difference(M2, M2, "a", "b")), Code.MODEL_CONFLICT);
        assertCode(() -> load(difference(M2, M1, "x", "b")), Code.MODEL_CONFLICT);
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

    // [utest->dsn~difference-model-export~2]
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
        store = new VersionStore(new MemoryEventLogs().create("copy"), Clock.systemUTC());
        load(full(M1, "a", false));
        load(text);
        var expected = org.apache.jena.graph.GraphMemFactory.createDefaultGraphSameTerm();
        secondHeader.find().forEach(expected::add);
        expected.add(NodeFactory.createURI("urn:uuid:" + M2), ModelHeaders.SUPERSEDES, NodeFactory.createURI("urn:uuid:" + M1));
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

    // [utest->dsn~difference-model-import~4]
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

    // [utest->dsn~difference-model-import~4]
    // [utest->dsn~full-model-import~4]
    @Test
    void aModelCanHaveAnIdentifierThatIsNoUuid() {
        load(full("m1", "a", false).replace("urn:uuid:m1", "#_m1"));
        assertThat(ModelHeaders.model(header())).contains(NodeFactory.createURI("urn:uuid:m1"));
        assertCode(() -> load(full("m1", "b", false).replace("urn:uuid:m1", "#_m1")), Code.MODEL_CONFLICT);
        load(difference("m2", "m1", "a", "b").replace("urn:uuid:m", "#_m"));
        assertThat(ModelHeaders.model(header())).contains(NodeFactory.createURI("urn:uuid:m2"));
        assertThat(header().contains(NodeFactory.createURI("urn:uuid:m2"), ModelHeaders.SUPERSEDES, NodeFactory.createURI("urn:uuid:m1"))).isTrue();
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

    private static final Part BOUNDARY = new Part("EQ:border", Part.Kind.BOUNDARY);

    private Graph graphOf(Node name) {
        return store.state(Selector.DEFAULT).graph(name);
    }

    private static Graph dataset(String turtle) {
        return graph("PREFIX dcat: <http://www.w3.org/ns/dcat#> PREFIX dcterms: <http://purl.org/dc/terms/> PREFIX prov: <http://www.w3.org/ns/prov#> "
                + "PREFIX xsd: <http://www.w3.org/2001/XMLSchema#> " + turtle);
    }

    // [utest->dsn~header-forms~1]
    // [utest->dsn~cimxml-reader~5]
    // [utest->dsn~logical-graph-names~5]
    @Test
    void readsABoundaryWithTheNewHeader() {
        load(dataset(M1, "BD", "a"));
        assertThat(Part.all(store.state(Selector.DEFAULT))).containsExactly(BOUNDARY);
        // The header refers to no profile. The datatypes are correct nevertheless.
        assertThat(contains(graphOf(BOUNDARY.model()), ":" + B1 + " a cim:Breaker ; cim:Switch.normalOpen false")).isTrue();
        assertThat(dataset(":" + M1 + " a dcat:Dataset ; dcterms:description 'A border'@en ; dcat:version '1.0.0' ;"
                + " dcat:startDate '2026-01-01T00:00:00Z'^^xsd:dateTimeStamp ; prov:generatedAtTime '2026-12-24T08:00:00Z'^^xsd:dateTimeStamp")
                .stream().allMatch(graphOf(BOUNDARY.header())::contains)).isTrue();
        assertThat(load(dataset(M1, "BD", "a"))).isEmpty();
        assertCode(() -> load(dataset(M1, "BD", "b")), Code.MODEL_CONFLICT);
        // The next version replaces the boundary. A different boundary gets its own graphs.
        assertThat(load(dataset(M2, "BD", "b"))).isPresent();
        assertThat(Part.all(store.state(Selector.DEFAULT))).containsExactly(BOUNDARY);
        load(dataset(M1, "BD", "b").replace("example.org/border", "example.org/other"));
        assertThat(Part.all(store.state(Selector.DEFAULT))).containsExactly(BOUNDARY, new Part("EQ:other", Part.Kind.BOUNDARY));
        assertCode(() -> load(dataset(M1, "BD", "b").replace("example.org/border", "example.com/border")), Code.MODEL_CONFLICT);
    }

    // [utest->dsn~logical-graph-names~5]
    @Test
    void aBoundaryKeepsTheNameOfItsOldVersion() {
        var first = cimXml.read(new ByteArrayInputStream(dataset(M1, "BD", "a").getBytes(StandardCharsets.UTF_8)));
        store.commit(Selector.MAIN, null, INFO, state -> cimXml.changes(state, first, new Part.Target("North", null)));
        load(dataset(M2, "BD", "b"));
        assertThat(Part.all(store.state(Selector.DEFAULT))).containsExactly(new Part("EQ:North", Part.Kind.BOUNDARY));
    }

    private static Part datasetPart(List<String> conformsTo, List<String> keywords, Part.Kind kind) {
        return Part.ofDataset(ALL, conformsTo, keywords, List.of("http://example.org/border"), new Part.Target(null, kind));
    }

    // [utest->dsn~logical-graph-names~5]
    @Test
    void theKeywordTellsThePurposeOfADataset() {
        var cim = "http://iec.ch/TC57/CIM100#";
        var ap = "https://ap.cim4.eu/";
        assertThat(datasetPart(List.of(cim), List.of("CD"), null).model()).hasToString("cgmes:common:EQ");
        assertThat(datasetPart(List.of(cim, ap + "Topology/3.0"), List.of("BD"), null).model()).hasToString("cgmes:boundary:TP:border");
        // The files use the address of the profile, and not the address of its vocabulary.
        assertThat(datasetPart(List.of(cim, ap + "RemedialAction/2.5"), List.of("Other"), null).model()).hasToString("cgmes:model:RA");
        assertThat(datasetPart(List.of(cim), List.of("RA"), null).model()).hasToString("cgmes:model:RA");
        // The parameter of the client is more important than the keyword.
        assertThat(datasetPart(List.of(ap + "CoreEquipment/3.0"), List.of("BD"), Part.Kind.GRID).model()).hasToString("cgmes:model:EQ");
        assertThat(datasetPart(List.of(cim), List.of(), Part.Kind.BOUNDARY)).isEqualTo(BOUNDARY);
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
        assertThat(graphOf(BOUNDARY.header()).stream().filter(t -> t.getSubject().isBlank())).hasSize(2);
        var text = write(out -> cimXml.writeFull(graphOf(BOUNDARY.header()), graphOf(BOUNDARY.model()), out));
        assertThat(contains(graphOf(BOUNDARY.model()), ":" + B1 + " cim:IdentifiedObject.name 'a'@en")).isTrue();
        assertThat(text).contains("<dcat:Dataset rdf:about=\"urn:uuid:" + M1, "xml:lang=\"en\"").doesNotContain("FullModel", "xmlns:md");
        assertThat(load(text)).as(text).isEmpty();
    }

    // [utest->dsn~header-forms~1]
    // [utest->dsn~difference-model-import~4]
    // [utest->dsn~difference-model-export~2]
    @Test
    void appliesAndWritesADifferenceSet() {
        load(dataset(M1, "BD", "a"));
        var first = store.state(Selector.DEFAULT);
        load(differenceSet(M2, M1, "a", "b"));
        var second = store.state(Selector.DEFAULT);
        assertThat(contains(graphOf(BOUNDARY.model()), ":" + B1 + " cim:IdentifiedObject.name 'b' . :" + B2 + " cim:Switch.normalOpen true")).isTrue();
        // The keyword and the series come from the previous version.
        assertThat(dataset(":" + M2 + " a dcat:Dataset ; dcat:previousVersion :" + M1 + " ; dcat:keyword 'BD' ; dcat:version '1.1.0' ;"
                + " dcat:isVersionOf <http://example.org/border>").stream().allMatch(graphOf(BOUNDARY.header())::contains)).isTrue();

        var text = write(out -> cimXml.writeDifference(first.graph(BOUNDARY.header()), first.graph(BOUNDARY.model()),
                second.graph(BOUNDARY.header()), second.graph(BOUNDARY.model()), out));
        assertThat(text).contains("<dcatcim:DifferenceSet", "<dcatcim:forwardDifferences", "<dcat:previousVersion rdf:resource=\"urn:uuid:" + M1);
        store = new VersionStore(new MemoryEventLogs().create("copy"), Clock.systemUTC());
        load(dataset(M1, "BD", "a"));
        load(text);
        assertThat(graphOf(BOUNDARY.header()).isIsomorphicWith(second.graph(BOUNDARY.header()))).as(text).isTrue();
        assertThat(graphOf(BOUNDARY.model()).isIsomorphicWith(second.graph(BOUNDARY.model()))).as(text).isTrue();
    }
}
