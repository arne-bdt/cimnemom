package io.github.arnebdt.cimnemom.nmm;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.shacl.vocabulary.SHACL;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The profile for the mapping of time series: a supplied profile whose data is independent. */
@SpringBootTest(classes = NmmApplication.class, properties = {"spring.config.name=nmm",
        "nmm.schemas-directory=tests/nmm/resources/schemas/cgmes-3.0"}, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SuppliedProfileTest extends GridTestBase {

    private static final String T = "https://github.com/SOPTIM/cimnemom/time-series-mapping#";
    private static final String PROFILE = "https://github.com/SOPTIM/cimnemom/profiles/TimeSeriesMapping/1.0";
    private static final String CIM = "http://iec.ch/TC57/CIM100#";
    private static final String GRAPH = "cgmes:model:TSM:example.org_north";
    private static final String SHAPES = "cgmes:shapes:TimeSeriesMapping";
    private static final String PREFIXES = "PREFIX cim: <" + CIM + "> PREFIX xsd: <http://www.w3.org/2001/XMLSchema#> PREFIX tsm: <" + T + "> ";
    private static final String LOAD = "aaaaaaaa-0000-4000-8000-000000000001";
    private static final String OTHER_LOAD = "aaaaaaaa-0000-4000-8000-000000000002";
    private static final String PROVIDER = "dddddddd-0000-4000-8000-000000000001";
    private static final String SERIES = "cccccccc-0000-4000-8000-000000000001";

    private static String target(String object, String share) {
        return "<tsm:NumberTarget rdf:ID=\"_" + object.replace('a', 'b') + "\"><tsm:TimeSeriesTarget.TimeSeries rdf:resource=\"#_" + SERIES + "\"/><tsm:TimeSeriesTarget.IdentifiedObject rdf:resource=\"#_" + object
                + "\"/><tsm:TimeSeriesTarget.PropertyReference rdf:resource=\"" + CIM + "EnergyConsumer.p\"/><tsm:TimeSeriesTarget.profile>SSH</tsm:TimeSeriesTarget.profile><tsm:NumberTarget.rule rdf:resource=\"" + T
                + "TimeSeriesRule.mean\"/><tsm:NumberTarget.share>" + share + "</tsm:NumberTarget.share><tsm:NumberTarget.unit>MW</tsm:NumberTarget.unit><tsm:NumberTarget.factor>1</tsm:NumberTarget.factor></tsm:NumberTarget>";
    }

    /** @param more more properties of the header */
    private static String mapping(String more, String... targets) {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#" xmlns:cim="%s" xmlns:tsm="%s" xmlns:md="http://iec.ch/TC57/61970-552/ModelDescription/1#">
                <md:FullModel rdf:about="urn:uuid:%s"><md:Model.version>1</md:Model.version><md:Model.modelingAuthoritySet>%s</md:Model.modelingAuthoritySet>
                <md:Model.profile>%s</md:Model.profile>%s</md:FullModel>
                <tsm:TimeSeriesProvider rdf:ID="_%s"><cim:IdentifiedObject.mRID>%s</cim:IdentifiedObject.mRID><cim:IdentifiedObject.name>PLANS</cim:IdentifiedObject.name><tsm:TimeSeriesProvider.group>forecast</tsm:TimeSeriesProvider.group></tsm:TimeSeriesProvider>
                <tsm:TimeSeries rdf:ID="_%s"><cim:IdentifiedObject.mRID>%s</cim:IdentifiedObject.mRID><cim:IdentifiedObject.name>LF.1</cim:IdentifiedObject.name><tsm:TimeSeries.TimeSeriesProvider rdf:resource="#_%s"/></tsm:TimeSeries>
                %s</rdf:RDF>""".formatted(CIM, T, id('6'), NORTH, PROFILE, more, PROVIDER, PROVIDER, SERIES, SERIES, PROVIDER, String.join("", targets));
    }

    private static JsonNode json(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isBetween(200, 299);
        return JsonMapper.shared().readTree(response.body());
    }

    private HttpResponse<String> supply(String parameters) throws Exception {
        return send("POST", "/" + dataset + "/supplied-profiles/TimeSeriesMapping" + parameters, null);
    }

    private JsonNode supplied() throws Exception {
        return json(send("GET", "/" + dataset + "/supplied-profiles", null)).get(0);
    }

    private HttpResponse<String> change(String update) throws Exception {
        return send("POST", "/" + dataset + "/update", PREFIXES + update, "Content-Type", "application/sparql-update");
    }

    private void loadGrid() throws Exception {
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq").replace("</rdf:RDF>", "<cim:EnergyConsumer rdf:ID=\"_" + LOAD + "\"><cim:IdentifiedObject.name>Load 1</cim:IdentifiedObject.name></cim:EnergyConsumer></rdf:RDF>"));
    }

    // [utest->dsn~supplied-profiles~1]
    @Test
    void anAdministratorAddsTheProfileAndItsShapes() throws Exception {
        assertThat(supplied().get("name").asString()).isEqualTo("TSM");
        assertThat(supplied().get("isAdded").asBoolean()).isFalse();
        assertThat(supplied().get("namespaces").toString()).isEqualTo("[\"" + CIM + "\"]");
        assertThat(json(supply("")).get("message").asString()).isEqualTo("Add the profile TimeSeriesMapping");
        assertThat(supplied().get("isCurrent").asBoolean()).isTrue();
        // A second request finds the same content, also with the blank nodes of the shapes.
        assertThat(supply("").statusCode()).isEqualTo(204);
        var schema = json(send("GET", "/" + dataset + "/schemas", null)).valueStream().filter(item -> item.get("name").asString().equals("TSM")).findFirst().orElseThrow();
        assertThat(schema.get("isIndependent").asBoolean()).isTrue();
        assertThat(schema.get("versions").toString()).contains(PROFILE);
        assertThat(json(send("GET", "/" + dataset + "/schemas", null)).valueStream().filter(item -> item.get("isResult").asBoolean()).map(item -> item.get("name").asString())).containsExactly("SV");
        // No name is unknown, and the set belongs only to this profile.
        var set = json(send("GET", "/" + dataset + "/profiles", null)).get("shapes").valueStream().filter(item -> item.get("graph").asString().equals(SHAPES)).findFirst().orElseThrow();
        assertThat(set.get("profiles").toString()).isEqualTo("[\"TSM\"]");
        assertThat(set.get("unknown").isEmpty()).as(set.toString()).isTrue();
        // An administrator changed the shapes. The page then tells that the content is different.
        assertThat(send("PUT", "/" + dataset + "/data?graph=" + encode(SHAPES), "<urn:a> <urn:b> 1 .", "Content-Type", TURTLE).statusCode()).isEqualTo(201);
        assertThat(supplied().get("isAdded").asBoolean()).isTrue();
        assertThat(supplied().get("isCurrent").asBoolean()).isFalse();
    }

    // [utest->dsn~supplied-profiles~1]
    @Test
    void theProfileUsesTheNamespaceOfTheGrid() throws Exception {
        assertProblem(send("POST", "/" + dataset + "/supplied-profiles/Other", null), 404, "not_found");
        assertThat(supply("?cim=" + encode("http://example.org/cim#")).body()).contains("Use the parameter cim", CIM);
        // A small schema with the namespace of CIM 18. After this, the administrator must select.
        var other = Files.readString(Path.of("src/nmm/resources/supplied-profiles/TimeSeriesMapping/profile.rdf")).replace("CIM_NAMESPACE", "https://cim.ucaiug.io/ns#")
                .replace(">TSM<", ">NEW<").replace("profiles/TimeSeriesMapping/1.0", "profiles/Other/1.0").replace("time-series-mapping#", "other#");
        assertThat(send("POST", "/" + dataset + "/schemas", other, "Content-Type", "application/rdf+xml").statusCode()).isEqualTo(201);
        assertThat(supply("").body()).contains("Use the parameter cim", "https://cim.ucaiug.io/ns#", CIM);
        assertThat(supply("?cim=" + encode("https://cim.ucaiug.io/ns#")).statusCode()).isEqualTo(201);
        assertThat(send("GET", "/" + dataset + "/data?graph=" + encode(SHAPES), null, "Accept", "application/n-triples").body()).contains("https://cim.ucaiug.io/ns#IdentifiedObject.name").doesNotContain(CIM, "CIM_NAMESPACE");
        assertThat(send("GET", "/" + dataset + "/data?graph=cgmes:schema:TSM", null, "Accept", "application/n-triples").body()).contains("https://cim.ucaiug.io/ns#IdentifiedObject.name").doesNotContain(CIM, "CIM_NAMESPACE");
    }

    // [utest->dsn~independent-profiles~1]
    @Test
    void aMappingHasNoTimeNoPeriodAndNoLink() throws Exception {
        assertThat(supply("").statusCode()).isEqualTo(201);
        loadGrid();
        for (var more : List.of("<md:Model.scenarioTime>" + T1 + "</md:Model.scenarioTime>", "<md:Model.DependentOn rdf:resource=\"urn:uuid:" + EQ + "\"/>", "<md:Model.DependentOn rdf:resource=\"urn:uuid:" + id('9') + "\"/>")) {
            var response = load(mapping(more, target(LOAD, "1")).getBytes(), "application/xml");
            assertProblem(response, 400, "invalid");
            assertThat(response.body()).contains("has no scenario time, no period and no link");
        }
        assertThat(load(mapping("", target(LOAD, "1")).getBytes(), "application/xml", "kind=common").statusCode()).isEqualTo(400);
        load(mapping("", target(LOAD, "1")));
        var info = "GRAPH <cgmes:model-info:TSM:example.org_north> { <" + GRAPH + "> ";
        for (var text : List.of("<http://iec.ch/TC57/61970-552/ModelDescription/1#Model.scenarioTime> \"" + T1 + "\"", "<https://arne-bdt.github.io/cimnemom/vocabulary#uses> <cgmes:model:EQ:example.org_north:20260101T003000Z>")) {
            var response = change("INSERT DATA { " + info + text + " } }");
            assertThat(response.statusCode()).isEqualTo(400);
            assertThat(response.body()).contains("no link to a different model");
        }
        // Other data can still have a time, and a mapping is a part of each context of its authority.
        assertThat(versions(context("scenarioTime=" + T1 + mas(NORTH)).get("models"))).contains("TSM 1");
    }

    /** With a time, a study would reject the exported mapping. */
    // [utest->dsn~master-data-export~3]
    @Test
    void anExportedMappingHasNoTime() throws Exception {
        make("MASTER_DATA");
        assertThat(supply("").statusCode()).isEqualTo(201);
        permitInMasterData("TSM");
        load(mapping("", target(LOAD, "1")));
        assertThat(change("INSERT DATA { GRAPH <cgmes:model:TSM:example.org_north> { <urn:uuid:" + SERIES + "> cim:IdentifiedObject.description 'new' } }").statusCode()).isEqualTo(201);
        var export = send("GET", "/" + dataset + "/cimxml?scenarioTime=" + encode(T1) + "&graph=" + encode("cgmes:model:TSM"), null);
        assertThat(export.statusCode()).as(export.body()).isEqualTo(200);
        assertThat(export.body()).contains("Model.Supersedes", id('6')).doesNotContain("scenarioTime");
        make("STUDY");
        assertThat(supply("").statusCode()).isEqualTo(201);
        load(export.body());
    }

    // [utest->dsn~supplied-profiles~1]
    // [utest->dsn~independent-profiles~1]
    @Test
    void theShapesFindIncorrectSharesAndMissingObjects() throws Exception {
        assertThat(supply("").statusCode()).isEqualTo(201);
        loadGrid();
        load(mapping("", target(LOAD, "1")));
        assertThat(messages()).isEmpty();
        assertThat(change("DELETE { GRAPH <" + GRAPH + "> { ?t tsm:NumberTarget.share ?old } } INSERT { GRAPH <" + GRAPH + "> { ?t tsm:NumberTarget.share 0.95 } } WHERE { GRAPH <" + GRAPH
                + "> { ?t tsm:NumberTarget.share ?old } }").statusCode()).isEqualTo(201);
        assertThat(messages()).singleElement().asString().startsWith("WARNING").contains("0.95", "A part of the power is missing");
        // The equipment does not contain the other load.
        load(mapping("", target(LOAD, "0.7"), target(OTHER_LOAD, "0.4")).replace(id('6'), id('7')));
        assertThat(messages()).hasSize(2).anyMatch(text -> text.startsWith("VIOLATION") && text.contains("1.1") && text.contains("counts two times"))
                .anyMatch(text -> text.startsWith("WARNING") && text.contains(OTHER_LOAD + "> has no name in the data"));
        // Rounded shares are correct.
        load(mapping("", target(LOAD, "0.6666"), target(OTHER_LOAD, "0.3333")).replace(id('6'), id('8')));
        assertThat(messages()).singleElement().asString().contains("has no name");
    }

    /** The severity and the message of each result of the shapes for the mapping. */
    private List<String> messages() throws Exception {
        var report = json(send("POST", "/" + dataset + "/validations?rules=profiles&scenarioTime=" + T1 + mas(NORTH), ""));
        var path = "/" + dataset + "/validations/" + report.get("id").asString();
        for (int i = 0; json(send("GET", path, null)).get("finished").isNull(); i++) {
            assertThat(i).isLessThan(200);
            Thread.sleep(50);
        }
        var results = GraphMemFactory.createDefaultGraph();
        RDFParser.fromString(send("GET", path + "/report", null, "Accept", "text/turtle").body(), Lang.TURTLE).parse(results);
        var found = new ArrayList<String>();
        results.find(Node.ANY, SHACL.resultMessage, Node.ANY).forEach(t -> found.add(results.find(t.getSubject(), SHACL.resultSeverity, Node.ANY).next().getObject().getLocalName().toUpperCase(Locale.ROOT)
                + " " + t.getObject().getLiteralLexicalForm()));
        return found;
    }
}
