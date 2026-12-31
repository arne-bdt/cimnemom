package io.github.arnebdt.cimnemom.nmm;

import static io.github.arnebdt.cimnemom.nmm.MoveTestGrid.BORDER;
import static io.github.arnebdt.cimnemom.nmm.MoveTestGrid.COMMON;
import static io.github.arnebdt.cimnemom.nmm.MoveTestGrid.uuid;
import static io.github.arnebdt.cimnemom.nmm.MoveTestGrid.iri;
import static io.github.arnebdt.cimnemom.nmm.MoveTestGrid.named;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class MoveTest extends MoveTestBase {

    // [utest->dsn~move-interface~5]
    @Test
    void theUserSeesThePlaces() throws Exception {
        loadAll();
        var targets = JsonMapper.shared().readTree(send("GET", "/" + dataset + "/moves/targets", null).body());
        assertThat(targets.valueStream().map(item -> item.get("place").get("kind").asString() + " " + item.get("place").get("mas").asString() + " " + item.get("creating"))).containsExactly(
                "grid " + NORTH + " [\"EQ\",\"SSH\"]", "grid " + SOUTH + " [\"EQ\"]", "boundary " + BORDER + " [\"EQ\"]", "common " + COMMON + " [\"EQ\"]");
    }

    // [utest->dsn~move-content~2]
    // [utest->dsn~move-links~5]
    // [utest->dsn~move-old-border~2]
    // [utest->dsn~move-proposals~2]
    @Test
    void aSubstationMovesWithItsPartsAndAsksAboutItsLinks() throws Exception {
        loadAll();
        var before = statements("model:");
        var body = request(FROM_NORTH, TO_SOUTH, selected("s1"), "");
        var preview = preview(body);
        // The table has only one user, and the machine of the control stays.
        assertThat(names(preview.get("objects"), "object")).containsExactlyInAnyOrderElementsOf(SUBSTATION);
        assertThat(kinds(preview)).containsExactly("FROM_STAYING RegulatingControl.Terminal: control", "FROM_STAYING Terminal.ConnectivityNode: half line",
                "TO_STAYING ConformLoad.LoadGroup: group", "TO_STAYING OperationalLimit.OperationalLimitType: patl", "TO_STAYING Substation.Region: region");
        assertThat(preview.get("isPossible").asBoolean()).isFalse();
        assertThat(preview.get("problems")).isEmpty();
        assertThat(preview.get("brokenLinks")).isEmpty();
        // The line to the old border brings its injection, but the line inside the grid has no border.
        var lines = question(preview, "FROM_STAYING", "Terminal.ConnectivityNode").get("objects");
        var half = lines.valueStream().filter(line -> line.get("name").asString().equals("half")).findFirst().orElseThrow();
        assertThat(NAMES.get(half.get("border").get("object").asString())).isEqualTo("border-node");
        assertThat(names(half.get("border").get("with"), "object")).containsExactly("injection");
        assertThat(half.get("isInside").asBoolean()).isFalse();
        assertThat(lines.valueStream().filter(line -> line.has("border"))).hasSize(1);
        // The same name and the same values are the best proposal.
        var type = question(preview, "TO_STAYING", "OperationalLimit.OperationalLimitType").get("objects").get(0);
        assertThat(names(type.get("proposals"), "object")).containsExactly("south-patl", "south-long");
        assertThat(type.get("proposals").get(0).get("sameName").asBoolean()).isTrue();
        assertThat(move(preview, body).statusCode()).isEqualTo(409);

        var answered = request(FROM_NORTH, TO_SOUTH, selected("s1"), answers(preview, "FROM_STAYING RegulatingControl.Terminal OPEN", "FROM_STAYING Terminal.ConnectivityNode OPEN",
                "FROM_STAYING Terminal.ConnectivityNode MOVE half", "TO_STAYING ConformLoad.LoadGroup USE group south-group", "TO_STAYING OperationalLimit.OperationalLimitType USE",
                "TO_STAYING Substation.Region OPEN"));
        // Now the target is on the two sides of the old border.
        var old = question(preview(answered), "OLD_BORDER", "Terminal.ConnectivityNode");
        assertThat(old.get("isAnswered").asBoolean()).isFalse();
        answered = answered.replaceFirst("]}$", ",{\"question\":\"" + old.get("id").asString() + "\",\"answer\":\"KEEP\"}]}");
        var complete = preview(answered);
        assertThat(complete.get("isPossible").asBoolean()).as(complete.toString()).isTrue();
        assertThat(complete.get("openLinks").valueStream().map(link -> NAMES.get(link.get("object").asString()) + " " + NAMES.get(link.get("target").asString()) + " " + link.get("targetName")))
                .containsExactlyInAnyOrder("control b1-t null", "line-1 n1 \"n1\"", "s1 region \"region\"");
        var all = Stream.concat(SUBSTATION.stream(), HALF.stream()).toList();
        assertThat(names(complete.get("objects"), "object")).containsExactlyInAnyOrderElementsOf(all);
        var response = move(complete, answered);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        assertThat(JsonMapper.shared().readTree(response.body()).get("message").asString()).isEqualTo("Move 21 objects from " + NORTH + " to " + SOUTH);
        assertThat(objectsIn(EQ_SOUTH)).containsAll(all).contains("south-half");
        assertThat(objectsIn(EQ_NORTH)).doesNotContainAnyElementsOf(all).contains("line", "control", "patl", "group");
        // The operating data of the moved objects makes a new model with the scenario time of the old one.
        assertThat(objectsIn(EQ_SOUTH.replace("EQ", "SSH"))).containsExactlyInAnyOrder("b1", "load");
        assertThat(objectsIn(EQ_NORTH.replace("EQ", "SSH"))).containsExactlyInAnyOrder("b2", "machine");
        var report = context("scenarioTime=" + T1 + mas(SOUTH));
        assertThat(report.get("models").valueStream().map(item -> item.get("profile").asString() + " " + item.get("mas").asString())).contains("SSH " + SOUTH, "EQ " + SOUTH, "EQ " + BORDER, "EQ " + COMMON);
        // Only the replaced links are different.
        assertThat(statements("model:").replace(iri("south-group") + "\n", iri("group") + "\n").lines().sorted().toList())
                .hasSameSizeAs(before.lines().toList());

        // The undo brings everything back.
        var commit = JsonMapper.shared().readTree(response.body()).get("id").asString();
        var revert = post("/version/revert", "{\"branch\":\"main\",\"commit\":\"" + commit + "\"}");
        assertThat(revert.statusCode()).as(revert.body()).isEqualTo(201);
        assertThat(statements("model:")).isEqualTo(before);
        assertThat(objectsIn(EQ_SOUTH.replace("EQ", "SSH"))).isEmpty();
    }

    // [utest->dsn~move-commit~3]
    @Test
    void theWayBackGivesTheSameData() throws Exception {
        loadAll();
        var north = query("SELECT ?s ?p ?o { GRAPH <" + EQ_NORTH + "> { ?s ?p ?o } } ORDER BY ?s ?p ?o", "");
        var all = statements("model:");
        moved(open(FROM_NORTH, TO_SOUTH));
        assertThat(statements("model:")).isEqualTo(all);
        assertThat(query("SELECT ?s ?p ?o { GRAPH <" + EQ_NORTH + "> { ?s ?p ?o } } ORDER BY ?s ?p ?o", "")).isNotEqualTo(north);
        moved(open(TO_SOUTH, FROM_NORTH));
        assertThat(query("SELECT ?s ?p ?o { GRAPH <" + EQ_NORTH + "> { ?s ?p ?o } } ORDER BY ?s ?p ?o", "")).isEqualTo(north);
        assertThat(statements("model:")).isEqualTo(all);
    }

    // [utest->dsn~move-commit~3]
    @Test
    void anOldPreviewIsNotSufficient() throws Exception {
        loadAll();
        var body = open(FROM_NORTH, TO_SOUTH);
        var preview = preview(body);
        assertProblem(post("/moves", body), 400, "invalid");
        change("INSERT DATA { GRAPH <" + EQ_NORTH + "> { <urn:uuid:" + uuid("new") + "> a cim:Breaker ; cim:Equipment.EquipmentContainer <" + iri("v1") + "> } }");
        assertProblem(move(preview, body), 412, "precondition_failed");
        assertThat(names(preview(body).get("objects"), "object")).contains(iri("new"));
    }

    // [utest->dsn~move-content~2]
    @Test
    void theUserCanTakeObjectsOutAndMoveSingleObjects() throws Exception {
        loadAll();
        var without = preview(request(FROM_NORTH, TO_SOUTH, selected("s1"), ",\"without\":[\"" + iri("tr") + "\",\"" + iri("load") + "\"]"));
        assertThat(names(without.get("objects"), "object")).containsExactlyInAnyOrder("s1", "v1", "n1", "b1", "b1-t", "b1-set", "b1-limit");
        var alone = preview(request(FROM_NORTH, TO_SOUTH, only("region"), ""));
        assertThat(names(alone.get("objects"), "object")).containsExactly("region");
        assertThat(kinds(alone)).containsExactly("FROM_STAYING Substation.Region: s1 s2", "TO_STAYING SubGeographicalRegion.Region: country");
        // A region with all its users contains the complete grid, without the objects that only the setting gives to a different owner.
        assertThat(names(preview(request(FROM_NORTH, TO_SOUTH, selected("region"), "")).get("objects"), "object")).contains("s1", "s2", "b1", "b2", "machine", "control", "unit");
        // The loads of a load group have links to it, but these are no connections.
        assertThat(question(preview(request(FROM_NORTH, TO_SOUTH, only("group"), "")), "FROM_STAYING", "ConformLoad.LoadGroup").get("objects").get(0).has("isInside")).isFalse();
        // The machine takes its control. Its unit belongs to the second substation.
        var machine = preview(request(FROM_NORTH, TO_SOUTH, selected("machine"), ""));
        assertThat(names(machine.get("objects"), "object")).containsExactlyInAnyOrder("machine", "machine-t", "control");
        assertThat(question(machine, "TO_STAYING", "RotatingMachine.GeneratingUnit").get("choices").toString()).isEqualTo("[\"USE\",\"MOVE\",\"OPEN\"]");
        var withUnit = preview(request(FROM_NORTH, TO_SOUTH, selected("machine"), answers(machine, "TO_STAYING RotatingMachine.GeneratingUnit MOVE")));
        assertThat(names(withUnit.get("objects"), "object")).contains("unit");
        // The region is an owner of the substation, thus it moves without the other substation.
        var station = preview(request(FROM_NORTH, TO_SOUTH, selected("s1"), ""));
        var withRegion = preview(request(FROM_NORTH, TO_SOUTH, selected("s1"), answers(station, "TO_STAYING Substation.Region MOVE")));
        assertThat(names(withRegion.get("objects"), "object")).contains("region").doesNotContain("s2", "country");
        assertThat(names(question(withRegion, "FROM_STAYING", "Substation.Region").get("objects"), "object")).containsExactly("s2");
        // The user sees this answer again and can change it.
        var answered = question(withRegion, "TO_STAYING", "Substation.Region");
        assertThat(answered.get("isAnswered").asBoolean()).isTrue();
        assertThat(answered.get("objects").get(0).get("answer").asString()).isEqualTo("MOVE");
        assertThat(names(answered.get("objects"), "object")).containsExactly("region");
        assertThat(answered.get("objects").get(0).get("moved").toString()).isEqualTo("[\"" + iri("s1") + "\"]");
        // An object cannot move and stay. The question is then open again.
        var both = preview(request(FROM_NORTH, TO_SOUTH, selected("s1"), answers(station, "TO_STAYING Substation.Region MOVE") + ",\"without\":[\"" + iri("region") + "\"]"));
        assertThat(names(both.get("objects"), "object")).doesNotContain("region");
        assertThat(question(both, "TO_STAYING", "Substation.Region").get("isAnswered").asBoolean()).isFalse();
        assertThat(question(both, "TO_STAYING", "Substation.Region").get("objects").get(0).has("answer")).isFalse();
    }

    // [utest->dsn~move-links~5]
    @Test
    void theAnswersMustAgreeWithTheQuestions() throws Exception {
        loadAll();
        var preview = preview(request(FROM_NORTH, TO_SOUTH, selected("s1"), ""));
        for (var answer : List.of("TO_STAYING Substation.Region STAY", "TO_STAYING Substation.Region USE region south-group", "TO_STAYING Substation.Region USE region s2")) {
            assertProblem(post("/moves/preview", request(FROM_NORTH, TO_SOUTH, selected("s1"), answers(preview, answer))), 400, "invalid");
        }
        for (var body : List.of("{}", request(FROM_NORTH, FROM_NORTH, selected("s1"), ""), request(FROM_NORTH, TO_SOUTH, "", ""), request(FROM_NORTH, TO_SOUTH, "null", ""),
                request(FROM_NORTH, TO_SOUTH, "{}", ""), request(FROM_NORTH, TO_SOUTH, selected("s1"), ",\"answers\":[{}]"), request("{\"kind\":\"grid\"}", TO_SOUTH, selected("s1"), ""),
                request(FROM_NORTH, TO_SOUTH, "{\"object\":\"a b\"}", ""), request(FROM_NORTH, TO_SOUTH, selected("s1"), ",\"without\":[\"" + iri("s1") + "\"]"),
                request(FROM_NORTH, place("common", COMMON), "{\"object\":\"" + iri("region") + "\",\"parts\":true}", ""))) {
            assertProblem(post("/moves/preview", body), 400, "invalid");
        }
        assertProblem(post("/moves/preview?start=EQ", request(FROM_NORTH, TO_SOUTH, selected("s1"), "")), 400, "invalid");
        assertProblem(post("/moves/preview", request(FROM_NORTH, TO_SOUTH, selected("s1", "south-region"), "")), 404, "not_found");
        assertProblem(post("/moves/preview", request(FROM_NORTH, TO_SOUTH, selected("south-region", "south-country"), "")), 404, "not_found");
        assertProblem(post("/moves/preview", request(FROM_NORTH, place("grid", "http://example.org/none"), selected("s1"), "")), 404, "not_found");
    }

    // [utest->dsn~move-schemas~3]
    // [utest->dsn~move-links~5]
    @Test
    void aBoundaryGetsOnlyObjectsOfItsProfile() throws Exception {
        loadAll();
        var target = place("boundary", BORDER);
        var problem = preview(request(FROM_NORTH, target, selected("b1"), "")).get("problems").get(0);
        assertThat(problem.get("text").asString()).contains("EQBD", "#Breaker");
        assertThat(problem.get("names").valueStream().map(JsonNode::asString)).contains("http://iec.ch/TC57/CIM100#Breaker");
        var node = request(FROM_NORTH, target, selected("n1"), "");
        var preview = preview(node);
        // The terminals can refer to a node of the boundary. The node cannot refer to a voltage level of the grid.
        assertThat(kinds(preview)).containsExactly("TO_STAYING ConnectivityNode.ConnectivityNodeContainer: v1");
        assertThat(question(preview, "TO_STAYING", "ConnectivityNode.ConnectivityNodeContainer").get("choices").toString()).isEqualTo("[\"USE\",\"MOVE\",\"COPY\"]");
        assertThat(preview.get("problems")).isEmpty();
        assertProblem(move(preview, node), 409, "model_conflict");
        moved(request(FROM_NORTH, target, selected("n1"), answers(preview, "TO_STAYING ConnectivityNode.ConnectivityNodeContainer USE v1 border-line")));
        assertThat(objectsIn("cgmes:boundary:EQ:example.org_border:20260101T003000Z")).containsExactlyInAnyOrder("border-line", "border-node", "n1");
        assertThat(objectsIn(EQ_NORTH)).contains("b1-t").doesNotContain("n1");
        // The way back: the terminals of the grid already refer to the node.
        var back = preview(request(target, FROM_NORTH, selected("n1"), ""));
        assertThat(kinds(back)).isEmpty();
        assertThat(back.get("isPossible").asBoolean()).isTrue();
    }

    // [utest->dsn~move-links~5]
    // [utest->dsn~move-commit~3]
    @Test
    void commonDataMovesAloneAndComesBack() throws Exception {
        loadAll();
        var target = place("common", COMMON);
        change("INSERT DATA { GRAPH <" + EQ_SOUTH + "> { <" + iri("south-region") + "> cim:SubGeographicalRegion.Region <" + iri("country") + "> } }");
        var country = request(FROM_NORTH, target, selected("country"), "");
        var preview = preview(country);
        assertThat(kinds(preview)).isEmpty();
        assertThat(names(preview.get("objects"), "object")).containsExactly("country");
        assertThat(moved(country).get("message").asString()).startsWith("Move 1 object from");
        assertThat(objectsIn("cgmes:common:EQ:example.org_common:20260101T003000Z")).containsExactlyInAnyOrder("base", "country");
        // The other authority uses the object. The user must know this before the way back.
        var back = request(target, FROM_NORTH, selected("country"), "");
        var question = question(preview(back), "FROM_OTHERS", "SubGeographicalRegion.Region");
        assertThat(question.get("choices").toString()).isEqualTo("[\"OPEN\"]");
        assertThat(question.get("objects").get(0).get("object").asString()).isEqualTo(EQ_SOUTH);
        moved(request(target, FROM_NORTH, selected("country"), answers(preview(back), "FROM_OTHERS SubGeographicalRegion.Region OPEN")));
        assertThat(objectsIn(EQ_NORTH)).contains("country");
        // A boundary cannot refer to a grid. Thus its object holds the common object there.
        change("INSERT DATA { GRAPH <cgmes:boundary:EQ:example.org_border:20260101T003000Z> { <" + iri("border-node") + "> cim:IdentifiedObject.test <" + iri("base") + "> } }");
        var base = preview(request(target, FROM_NORTH, selected("base"), ""));
        assertThat(base.get("problems").get(0).get("kind").asString()).isEqualTo("USED");
        assertProblem(move(base, request(target, FROM_NORTH, selected("base"), "")), 409, "model_conflict");
    }

    // [utest->dsn~move-times~2]
    // [utest->dsn~move-links~5]
    @Test
    void commonDataNeedsTheProfileOfTheObject() throws Exception {
        loadAll(MoveTestGrid.model("DiagramLayout", NORTH, T1, MoveTestGrid.diagram(), uuid("CoreEquipment" + NORTH + T1)));
        var drawing = preview(request(FROM_NORTH, place("common", COMMON), selected("drawing"), ""));
        assertThat(drawing.get("problems").get(0).get("kind").asString()).isEqualTo("NO_DATA");
        // Common data cannot refer to a grid, and also not to a boundary.
        assertThat(question(drawing, "TO_STAYING", "DiagramObject.IdentifiedObject").get("choices").toString()).isEqualTo("[\"USE\",\"MOVE\"]");
        change("INSERT DATA { GRAPH <" + EQ_NORTH + "> { <" + iri("group") + "> cim:LoadGroup.test <" + iri("border-node") + "> } }");
        var group = preview(request(FROM_NORTH, place("common", COMMON), selected("group"), ""));
        assertThat(question(group, "TO_STAYING", "LoadGroup.test").get("choices").toString()).isEqualTo("[\"USE\"]");
    }

    // [utest->dsn~move-commit~3]
    @Test
    void anObjectNeverGetsTwoValues() throws Exception {
        loadAll();
        change("INSERT DATA { GRAPH <" + EQ_SOUTH + "> { <" + iri("unit") + "> a cim:ThermalGeneratingUnit ; cim:IdentifiedObject.name 'different' ; cim:IdentifiedObject.description 'south' } }");
        var body = request(FROM_NORTH, TO_SOUTH, only("unit"), "");
        var preview = preview(body);
        var value = question(preview, "VALUE", "IdentifiedObject.name");
        assertThat(value.get("objects").get(0).get("source").toString() + value.get("objects").get(0).get("target")).isEqualTo("[{\"value\":\"unit\"}][{\"value\":\"different\"}]");
        assertThat(preview.get("statements").get(0).get("equal").asInt()).isEqualTo(1);
        var stay = "FROM_STAYING RotatingMachine.GeneratingUnit OPEN";
        var container = "TO_STAYING Equipment.EquipmentContainer OPEN";
        for (var side : List.of("SOURCE", "TARGET")) {
            var answered = request(FROM_NORTH, TO_SOUTH, only("unit"), answers(preview, stay, container, "VALUE IdentifiedObject.name " + side));
            var commit = moved(answered).get("id").asString();
            assertThat(query("SELECT ?n ?d { GRAPH ?g { <" + iri("unit") + "> <http://iec.ch/TC57/CIM100#IdentifiedObject.name> ?n ; <http://iec.ch/TC57/CIM100#IdentifiedObject.description> ?d } }", ""))
                    .isEqualTo("n,d\n" + (side.equals("SOURCE") ? "unit" : "different") + ",south\n");
            assertThat(post("/version/revert", "{\"branch\":\"main\",\"commit\":\"" + commit + "\"}").statusCode()).isEqualTo(201);
        }
    }

    // [utest->dsn~move-links~5]
    @Test
    void anObjectThatABoundaryAlsoContainsNeedsADecision() throws Exception {
        loadAll();
        change("INSERT DATA { GRAPH <cgmes:boundary:EQ:example.org_border:20260101T003000Z> { <" + iri("v1") + "> a cim:VoltageLevel } }");
        var preview = preview(request(FROM_NORTH, TO_SOUTH, selected("s1"), ""));
        assertThat(kinds(preview)).contains("SHARED VoltageLevel: v1");
        var stay = preview(request(FROM_NORTH, TO_SOUTH, selected("s1"), answers(preview, "SHARED VoltageLevel STAY")));
        assertThat(names(stay.get("objects"), "object")).doesNotContain("v1", "b1").contains("s1", "tr");
        assertThat(question(stay, "SHARED", "VoltageLevel").get("objects").get(0).get("answer").asString()).isEqualTo("STAY");
        assertThat(names(preview(request(FROM_NORTH, TO_SOUTH, selected("s1"), answers(preview, "SHARED VoltageLevel MOVE"))).get("objects"), "object")).contains("v1", "b1");
    }

    // [utest->dsn~move-content~2]
    // [utest->dsn~move-commit~3]
    @Test
    void objectsOfOtherProfilesAreInTheList() throws Exception {
        loadAll(MoveTestGrid.model("DiagramLayout", NORTH, T1, MoveTestGrid.diagram(), uuid("CoreEquipment" + NORTH + T1)),
                MoveTestGrid.model("GeographicalLocation", NORTH, T1, MoveTestGrid.places(), uuid("CoreEquipment" + NORTH + T1)),
                MoveTestGrid.model("GeographicalLocation", SOUTH, T1, named("CoordinateSystem", "south-system"), uuid("CoreEquipment" + SOUTH + T1)));
        var gl = "cgmes:model:GL:example.org_north:20260101T003000Z";
        change("INSERT DATA { GRAPH <" + gl + "> { <" + iri("place") + "> cim:Location.mainAddress [ a cim:StreetAddress ; cim:StreetAddress.townDetail [ a cim:TownDetail ; cim:TownDetail.name 'town' ] ] } }");
        var preview = preview(request(FROM_NORTH, TO_SOUTH, selected("s1"), ""));
        // The place belongs to the substation, but its coordinate system stays. The drawing belongs to its diagram.
        assertThat(kinds(preview)).contains("OTHER_PROFILE DiagramObject.IdentifiedObject: drawing", "OTHER_PROFILE Location.PowerSystemResources: place");
        assertThat(question(preview, "OTHER_PROFILE", "DiagramObject.IdentifiedObject").get("usual").asString()).isEqualTo("STAY");
        assertThat(question(preview, "OTHER_PROFILE", "Location.PowerSystemResources").has("usual")).isFalse();
        // A drawing of the boundary point does not bring its diagram to the line.
        change("INSERT DATA { GRAPH <cgmes:model:DL:example.org_north:20260101T003000Z> { <" + iri("border-drawing") + "> a cim:DiagramObject ; cim:DiagramObject.IdentifiedObject <" + iri("border-node")
                + "> ; cim:DiagramObject.Diagram <" + iri("diagram") + "> } }");
        preview = preview(request(FROM_NORTH, TO_SOUTH, selected("s1"), ""));
        var half = question(preview, "FROM_STAYING", "Terminal.ConnectivityNode").get("objects").valueStream().filter(line -> line.has("border")).findFirst().orElseThrow();
        assertThat(names(half.get("border").get("with"), "object")).containsExactly("injection");
        var first = answers(preview, "OTHER_PROFILE Location.PowerSystemResources MOVE", "OTHER_PROFILE DiagramObject.IdentifiedObject MOVE");
        var next = preview(request(FROM_NORTH, TO_SOUTH, selected("s1"), first));
        assertThat(names(next.get("objects"), "object")).contains("place", "place-point", "drawing", "drawing-point").doesNotContain("diagram", "system");
        assertThat(names(question(next, "TO_STAYING", "Location.CoordinateSystem").get("objects").get(0).get("proposals"), "object")).containsExactly("south-system");
        var others = new ArrayList<String>();
        next.get("questions").valueStream().filter(item -> !item.get("isAnswered").asBoolean()).map(item -> item.get("id").asString()).filter(id -> !id.contains("CoordinateSystem")).forEach(id -> others.add("{\"question\":\"" + id + "\",\"answer\":\"OPEN\"}"));
        others.add("{\"question\":\"" + question(next, "TO_STAYING", "Location.CoordinateSystem").get("id").asString() + "\",\"answer\":\"USE\",\"object\":\"" + iri("system") + "\",\"use\":\""
                + iri("south-system") + "\"}");
        moved(request(FROM_NORTH, TO_SOUTH, selected("s1"), first.replace("]", "," + String.join(",", others) + "]")));
        assertThat(objectsIn(gl)).containsExactly("other-place", "system");
        assertThat(query("SELECT ?t { GRAPH <" + gl.replace("north", "south") + "> { <" + iri("place") + "> <http://iec.ch/TC57/CIM100#Location.mainAddress> [ <http://iec.ch/TC57/CIM100#StreetAddress.townDetail> [ "
                + "<http://iec.ch/TC57/CIM100#TownDetail.name> ?t ] ] } }", "")).isEqualTo("t\ntown\n");
        assertThat(query("SELECT (COUNT(*) AS ?n) { GRAPH <" + gl + "> { ?s ?p ?o FILTER(ISBLANK(?s)) } }", "")).isEqualTo("n\n0\n");
    }

    // [utest->dsn~move-times~2]
    @Test
    void theLaterTimesMoveAlso() throws Exception {
        var t0 = "2025-12-31T23:30:00Z";
        loadAll(eq(NORTH, T2, MoveTestGrid.north()), eq(NORTH, t0, MoveTestGrid.north()), MoveTestGrid.model("SteadyStateHypothesis", NORTH, T2, MoveTestGrid.operation(), uuid("CoreEquipment" + NORTH + T2)),
                eq(SOUTH, T2, MoveTestGrid.south()), eq(SOUTH, t0, MoveTestGrid.south()));
        var body = open(FROM_NORTH, TO_SOUTH);
        assertThat(preview(body).get("times").toString()).isEqualTo("[\"" + T2 + "\"]");
        var later = preview(body, "?scenarioTime=" + T1);
        assertThat(later.get("times").toString()).isEqualTo("[\"" + T1 + "\",\"" + T2 + "\"]");
        assertThat(later.get("earlierTimes").toString()).isEqualTo("[\"" + t0 + "\"]");
        assertThat(later.get("statements").valueStream().map(item -> item.get("to").asString().replaceFirst("cgmes:model:(.*):example.org_south:.*T(..).*", "$1 $2") + " " + item.get("isNew").asBoolean()))
                .containsExactlyInAnyOrder("EQ 00 false", "EQ 01 false", "SSH 00 true", "SSH 01 true");
        assertThat(preview(body.replace("\"answers\"", "\"times\":\"ALL\",\"answers\""), "?scenarioTime=" + T1).get("times")).hasSize(3);
        var response = post("/moves?scenarioTime=" + T1, body, "If-Match", "\"" + later.get("commit").asString() + "\"");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        for (var time : List.of("20260101T003000Z", "20260101T013000Z")) {
            assertThat(objectsIn("cgmes:model:EQ:example.org_south:" + time)).contains("s1");
            assertThat(objectsIn("cgmes:model:SSH:example.org_south:" + time)).contains("b1");
            assertThat(objectsIn("cgmes:model:EQ:example.org_north:" + time)).doesNotContain("s1");
        }
        assertThat(objectsIn("cgmes:model:EQ:example.org_north:20251231T233000Z")).contains("s1");
    }

    // [utest->dsn~move-times~2]
    @Test
    void oneGraphOfTheTargetCannotGetValuesOfTwoTimes() throws Exception {
        loadAll();
        assertThat(send("PUT", "/" + dataset + "/time-resolutions", "{\"profiles\":{\"EQ\":\"daily\",\"SSH\":\"hourly\"}}", "Content-Type", JSON).statusCode()).isBetween(200, 201);
        load(MoveTestGrid.model("SteadyStateHypothesis", NORTH, T2, MoveTestGrid.operation(), uuid("CoreEquipment" + NORTH + T1)));
        // The equipment applies to the complete day. Thus the first hour is also a part of the move.
        var day = preview(open(FROM_NORTH, TO_SOUTH), "?scenarioTime=" + T2);
        assertThat(day.get("times").toString()).isEqualTo("[\"" + T1 + "\",\"" + T2 + "\"]");
        assertThat(day.get("statements")).hasSize(3);

        // The source has two versions of its equipment on this day, and the target has one.
        load(eq(NORTH, T2, MoveTestGrid.north()));
        assertThat(preview(open(FROM_NORTH, TO_SOUTH), "?scenarioTime=" + T1).get("isPossible").asBoolean()).isTrue();
        load(eq(NORTH, T2, MoveTestGrid.north().replace(">100<", ">200<")).replace("<md:Model.version>1<", "<md:Model.version>2<")
                .replaceFirst(uuid("CoreEquipment" + NORTH + T2), uuid("second")));
        var different = preview(open(FROM_NORTH, TO_SOUTH), "?scenarioTime=" + T1);
        assertThat(different.get("isPossible").asBoolean()).isFalse();
        assertThat(different.get("problems").get(0).get("kind").asString()).isEqualTo("TIMES");
        assertThat(different.get("problems").get(0).get("text").asString()).contains(iri("b1-limit"), "CurrentLimit.normalValue");
    }

    // [utest->dsn~move-times~2]
    @Test
    void theServiceMakesTheDataOfATimeThatTheTargetDoesNotHave() throws Exception {
        loadAll(eq(NORTH, T2, MoveTestGrid.north()), MoveTestGrid.model("SteadyStateHypothesis", NORTH, T2, MoveTestGrid.operation(), uuid("CoreEquipment" + NORTH + T2)));
        moved(open(FROM_NORTH, TO_SOUTH));
        var context = context("scenarioTime=" + T2 + mas(SOUTH));
        // The new data has the links to the boundary, to the common data and to each other.
        assertThat(context.get("models").valueStream().map(item -> item.get("profile").asString() + " " + item.get("mas").asString()))
                .containsExactlyInAnyOrder("EQ " + SOUTH, "SSH " + SOUTH, "EQ " + BORDER, "EQ " + COMMON);
        assertThat(objectsIn(EQ_SOUTH.replace("T00", "T01"))).containsExactlyInAnyOrderElementsOf(SUBSTATION);
        assertThat(objectsIn(EQ_SOUTH)).doesNotContain("s1");
    }

    // [utest->dsn~move-times~2]
    @Test
    void dataWithoutTimesMovesToABoundaryThatNoGridUses() throws Exception {
        var none = "http://example.org/unused";
        var models = Stream.of(MoveTestGrid.model("CoreEquipment", NORTH, T1, named("Line", "l1") + named("Line", "l2")), MoveTestGrid.model("EquipmentBoundary", none, T1, MoveTestGrid.border()))
                .map(model -> model.replaceFirst("<md:Model.scenarioTime>[^<]*</md:Model.scenarioTime>", "")).toArray(String[]::new);
        load(models);
        var body = request(FROM_NORTH, place("boundary", none), selected("l1"), "");
        assertThat(preview(body).get("times")).isEmpty();
        moved(body);
        assertThat(objectsIn("cgmes:boundary:EQ:example.org_unused")).containsExactlyInAnyOrder("border-line", "border-node", "l1");
        assertThat(objectsIn("cgmes:model:EQ:example.org_north")).containsExactly("l2");
        // A boundary usually applies to later times also.
        load(models[1].replace("<md:Model.version>", "<md:Model.scenarioTime>" + T1 + "</md:Model.scenarioTime><md:Model.version>").replaceFirst(uuid("EquipmentBoundary" + none + T1), uuid("next")));
        assertThat(preview(request(FROM_NORTH, place("boundary", none), selected("l2"), "")).get("statements").get(0).get("to").asString()).startsWith("cgmes:boundary:EQ:example.org_unused");
    }

    // [utest->dsn~move-schemas~3]
    @Test
    void theProfilesMustBeEqual() throws Exception {
        loadAll();
        change("INSERT DATA { GRAPH <" + EQ_NORTH.replace("model", "model-info") + "> { <" + EQ_NORTH + "> <http://iec.ch/TC57/61970-552/ModelDescription/1#Model.profile> "
                + "'http://iec.ch/TC57/ns/CIM/Operation-EU/3.0' } }");
        var body = open(FROM_NORTH, TO_SOUTH);
        var preview = preview(body);
        assertThat(preview.get("problems").get(0).get("kind").asString()).isEqualTo("SCHEMA");
        assertThat(preview.get("problems").get(0).get("text").asString()).contains("Operation-EU");
        assertProblem(move(preview, body), 409, "model_conflict");
    }

    // [utest->dsn~move-limits~2]
    @Test
    void aMoveHasLimits() throws Exception {
        loadAll();
        var many = new StringBuilder();
        for (int i = 0; i < 80; i++) {
            many.append(" <urn:uuid:").append(uuid("many" + i)).append("> a cim:Breaker ; cim:Equipment.EquipmentContainer <").append(iri("v1")).append("> .");
        }
        change("INSERT DATA { GRAPH <" + EQ_NORTH + "> {" + many + " } }");
        var problem = post("/moves/preview", request(FROM_NORTH, TO_SOUTH, selected("s1"), ""));
        assertProblem(problem, 413, "too_large");
        assertThat(problem.body()).contains("nmm.moves.max-objects");
        many.setLength(0);
        for (int i = 0; i < 5100; i++) {
            many.append(" <urn:uuid:").append(uuid("many" + i)).append("> cim:test <").append(iri("s2")).append("> .");
        }
        change("INSERT DATA { GRAPH <" + EQ_NORTH + "> {" + many + " } }");
        problem = post("/moves/preview", request(FROM_NORTH, TO_SOUTH, selected("s2"), ""));
        assertProblem(problem, 413, "too_large");
        assertThat(problem.body()).contains("nmm.moves.max-statements");
    }

    // [utest->dsn~move-effects~2]
    @Test
    void thePreviewNamesTheEffects() throws Exception {
        loadAll(MoveTestGrid.model("StateVariables", NORTH, T1, MoveTestGrid.object("SvStatus", "status", "SvStatus.inService=true", "SvStatus.ConductingEquipment>b1"),
                uuid("SteadyStateHypothesis" + NORTH + T1)));
        change("INSERT DATA { GRAPH <" + EQ_NORTH + "> { <" + iri("b1") + "> cim:Equipment.EquipmentContainer <" + iri("absent") + "> } }");
        assertThat(send("PUT", "/" + dataset + "/names/scada?mas=" + encode(NORTH), "Identifier,External name\n" + uuid("b1") + ",one\n" + uuid("b2") + ",two\n", "Content-Type", "text/csv").statusCode()).isIn(200, 201);
        assertThat(post("/projects", "{\"title\":\"New breaker\",\"target\":\"2040-01-01\",\"branch\":\"plan\"}").statusCode()).isEqualTo(201);
        assertThat(send("POST", "/" + dataset + "/update?branch=plan", "INSERT DATA { GRAPH <" + EQ_NORTH + "> { <" + iri("b1") + "> <urn:test> 'plan' } }", "Content-Type", "application/sparql-update").statusCode())
                .isEqualTo(201);
        var body = request(FROM_NORTH, TO_SOUTH, selected("s1"), "");
        var preview = preview(body);
        for (int i = 0; i < 50 && preview.get("projects").isEmpty(); i++) {
            // The service examines the projects in the background.
            Thread.sleep(200);
            preview = preview(body);
        }
        assertThat(preview.get("projects").get(0).get("title").asString()).isEqualTo("New breaker");
        assertThat(preview.get("results").toString()).contains("cgmes:model:SV:example.org_north");
        assertThat(preview.get("notMoved").toString()).isEqualTo("[{\"graph\":\"cgmes:names:scada:example.org_north\",\"objects\":1}]");
        assertThat(preview.get("brokenLinks").get(0).get("target").asString()).isEqualTo(iri("absent"));
        assertThat(names(preview.get("objects"), "object")).doesNotContain("status");
    }

    // [utest->dsn~move-interface~5]
    @Test
    void aStudyHasNoMoves() throws Exception {
        loadAll();
        var study = "s" + dataset;
        assertThat(post("/studies", "{\"name\":\"" + study + "\",\"start\":\"2026-01-01T00:00:00Z\",\"end\":\"2026-01-02T00:00:00Z\"}").statusCode()).isEqualTo(201);
        dataset = study;
        assertProblem(post("/moves/preview", request(FROM_NORTH, TO_SOUTH, selected("s1"), "")), 400, "invalid");
        assertProblem(send("GET", "/" + dataset + "/moves/targets", null), 400, "invalid");
    }
}
