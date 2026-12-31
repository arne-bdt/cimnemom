package io.github.arnebdt.cimnemom.nmm;

import static io.github.arnebdt.cimnemom.nmm.MoveTestGrid.BORDER;
import static io.github.arnebdt.cimnemom.nmm.MoveTestGrid.iri;
import static io.github.arnebdt.cimnemom.nmm.MoveTestGrid.named;
import static io.github.arnebdt.cimnemom.nmm.MoveTestGrid.object;
import static io.github.arnebdt.cimnemom.nmm.MoveTestGrid.terminal;
import static io.github.arnebdt.cimnemom.nmm.MoveTestGrid.uuid;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** New boundary points, the old border and copies, with small grids. */
class MoveBorderTest extends MoveTestBase {

    private static final String NODE = "Terminal.ConnectivityNode";
    private static final String EQ_BORDER = "cgmes:boundary:EQ:example.org_border:20260101T003000Z";
    private static final String NEW_BORDER = "http://example.org/north-south";

    private static final String OLD_BORDER = "OLD_BORDER EQ http://iec.ch/TC57/CIM100#ConnectivityNode http://iec.ch/TC57/CIM100#" + NODE;

    /** The answers, and the decision to keep the old boundary point. Its question only comes after the other answers. */
    private static String more(JsonNode preview, String... answers) {
        return more(preview, "KEEP", answers);
    }

    private static String more(JsonNode preview, String old, String[] answers) {
        return answers(preview, answers).replaceFirst("]$", ",{\"question\":\"" + OLD_BORDER + "\",\"answer\":\"" + old + "\"}]");
    }

    /** The answers to all questions about the first substation, except the ones about its lines. */
    private static final String[] OTHERS = {"FROM_STAYING RegulatingControl.Terminal OPEN", "TO_STAYING ConformLoad.LoadGroup OPEN", "TO_STAYING OperationalLimit.OperationalLimitType COPY",
            "TO_STAYING Substation.Region OPEN", "FROM_STAYING " + NODE + " MOVE half"};

    private static String[] with(String... answers) {
        return Stream.concat(Arrays.stream(OTHERS), Arrays.stream(answers)).toArray(String[]::new);
    }

    private static JsonNode subject(JsonNode preview, String kind, String property, String name) {
        return question(preview, kind, property).get("objects").valueStream().filter(item -> item.get("object").asString().equals(iri(name))).findFirst().orElseThrow();
    }

    private static Set<String> types(JsonNode items) {
        return items.valueStream().map(item -> item.get("type").asString().replaceFirst(".*#", "")).collect(Collectors.toSet());
    }

    private static String value(JsonNode object, String property) {
        return object.get("values").valueStream().filter(item -> item.get("property").asString().endsWith("#" + property)).map(item -> item.get("value").asString()).findFirst().orElse(null);
    }

    private String result(String... flows) {
        return MoveTestGrid.model("StateVariables", NORTH, T1, Arrays.stream(flows).map(flow -> {
            var parts = flow.split(" ");
            return object("SvPowerFlow", "flow-" + parts[0], "SvPowerFlow.Terminal>" + parts[0], "SvPowerFlow.p=" + parts[1], "SvPowerFlow.q=" + parts[2]);
        }).collect(Collectors.joining()), uuid("CoreEquipment" + NORTH + T1), uuid("SteadyStateHypothesis" + NORTH + T1));
    }

    /** The usual grids, and each of them has a control area for the interchange. */
    private void loadWithAreas(String... more) throws Exception {
        var type = "<cim:ControlArea.type rdf:resource=\"http://iec.ch/TC57/CIM100#ControlAreaTypeKind.Interchange\"/></cim:ControlArea>";
        loadAll(MoveTestGrid.north() + named("ControlArea", "north-area").replace("</cim:ControlArea>", type), MoveTestGrid.south() + named("ControlArea", "south-area").replace("</cim:ControlArea>", type), more);
    }

    private List<String> data(String graph) throws Exception {
        return query("SELECT ?s ?p ?o { GRAPH <" + graph + "> { ?s ?p ?o } }", "").lines().sorted().toList();
    }

    /** The message contains only the different statements. */
    private static void assertSame(List<String> actual, List<String> expected) {
        assertThat(actual.stream().filter(line -> !expected.contains(line))).as("more").isEmpty();
        assertThat(expected.stream().filter(line -> !actual.contains(line))).as("absent").isEmpty();
    }

    private void undo(String commit) throws Exception {
        var revert = post("/version/revert", "{\"branch\":\"main\",\"commit\":\"" + commit + "\"}");
        assertThat(revert.statusCode()).as(revert.body()).isEqualTo(201);
    }

    // [utest->dsn~move-border-points~2]
    // [utest->dsn~move-copies~1]
    // [utest->dsn~move-interface~5]
    @Test
    void aLineGetsABoundaryPointWithTwoInjections() throws Exception {
        loadWithAreas(result("line-1 7 -2"));
        var before = statements("");
        var first = preview(request(FROM_NORTH, TO_SOUTH, selected("s1"), ""));
        assertThat(first.get("boundaries")).hasSize(1);
        assertThat(first.get("boundaries").get(0).get("mas").asString()).isEqualTo(BORDER);
        assertThat(first.get("boundaries").get(0).get("isUsual").asBoolean()).isTrue();
        var line = subject(first, "FROM_STAYING", NODE, "line");
        assertThat(line.get("ends")).extracting(end -> NAMES.get(end.get("object").asString()) + " " + end.get("station").get("name").asString() + " " + end.get("isMoved").asBoolean())
                .containsExactly("n1 s1 true", "n2 s2 false");

        var body = request(FROM_NORTH, TO_SOUTH, selected("s1"), more(first, with("FROM_STAYING " + NODE + " BORDER line")));
        var preview = preview(body);
        assertThat(preview.get("isPossible").asBoolean()).as(preview.toString()).isTrue();
        assertThat(names(preview.get("objects"), "object")).doesNotContain("n1", "line");
        var point = preview.get("borderPoints").get(0);
        assertThat(NAMES.get(point.get("node").get("object").asString())).isEqualTo("n1");
        assertThat(point.get("isNew").asBoolean()).isFalse();
        // The boundary has no codes that the new point could use.
        assertThat(point.get("notes")).hasSize(1).allMatch(note -> note.asString().contains("country codes"));
        assertThat(types(point.get("created"))).containsExactlyInAnyOrder("Line", "BoundaryPoint", "EquivalentInjection", "Terminal", "TieFlow");
        var power = point.get("created").valueStream().filter(item -> item.get("type").asString().endsWith("#EquivalentInjection"))
                .collect(Collectors.toMap(item -> item.get("mas").asString(), item -> value(item, "EquivalentInjection.p") + " " + value(item, "EquivalentInjection.q")));
        // The line stays in the north. Its injection there takes the power that the line brings.
        assertThat(Float.parseFloat(power.get(NORTH).split(" ")[0])).isEqualTo(-7f);
        assertThat(Float.parseFloat(power.get(NORTH).split(" ")[1])).isEqualTo(2f);
        assertThat(Float.parseFloat(power.get(SOUTH).split(" ")[0])).isEqualTo(7f);
        assertThat(preview.get("copies")).hasSize(1);
        assertThat(preview.get("copies").get(0).get("original").get("name").asString()).isEqualTo("patl");

        var result = moved(body);
        assertThat(objectsIn(EQ_BORDER)).contains("n1", "border-node").hasSize(5);
        assertThat(objectsIn(EQ_NORTH)).contains("line", "patl").doesNotContain("n1", "s1");
        assertThat(objectsIn(EQ_SOUTH)).contains("s1", "b1").doesNotContain("n1", "line", "patl");
        assertThat(query("SELECT ?n { GRAPH <" + EQ_SOUTH + "> { <" + iri("b1-limit") + "> <http://iec.ch/TC57/CIM100#OperationalLimit.OperationalLimitType>/<http://iec.ch/TC57/CIM100#IdentifiedObject.name> ?n } }", ""))
                .contains("patl");
        // The preview and the move give the same identifiers.
        assertThat(objectsIn(EQ_BORDER)).containsAll(point.get("created").valueStream().filter(item -> item.get("mas").asString().equals(BORDER)).map(item -> item.get("object").asString()).toList());
        undo(result.get("id").asString());
        assertThat(statements("")).isEqualTo(before);
    }

    // [utest->dsn~move-internal-border~2]
    // [utest->dsn~move-border-templates~2]
    @Test
    void theWayBackRemovesTheNewPointCompletely() throws Exception {
        loadWithAreas();
        var north = data(EQ_NORTH);
        var south = data(EQ_SOUTH);
        var border = data(EQ_BORDER);
        var there = new String[] {"FROM_STAYING RegulatingControl.Terminal OPEN", "TO_STAYING ConformLoad.LoadGroup OPEN", "TO_STAYING OperationalLimit.OperationalLimitType OPEN",
                "TO_STAYING Substation.Region OPEN", "FROM_STAYING " + NODE + " MOVE half", "FROM_STAYING " + NODE + " BORDER line"};
        moved(request(FROM_NORTH, TO_SOUTH, selected("s1"), more(preview(request(FROM_NORTH, TO_SOUTH, selected("s1"), "")), there)));
        assertThat(query("SELECT ?t { GRAPH ?g { ?s a cim:TieFlow ; cim:TieFlow.Terminal ?t } }".replace("cim:", "http://iec.ch/TC57/CIM100#").replaceAll("(http://iec.ch/TC57/CIM100#[A-Za-z.]+)", "<$1>"), "")
                .lines().skip(1).map(NAMES::get)).containsExactlyInAnyOrder("line-1", "b1-t", "load-t", "tr-t", "half-1");

        // The injection of the south stays there, but it is no reason to keep the border.
        JsonNode preview = null;
        var body = "";
        var answers = "";
        do {
            body = answers;
            preview = preview(request(TO_SOUTH, FROM_NORTH, selected("s1", "half", "l2", "injection"), ",\"answers\":[" + answers + "]"));
            answers = preview.get("questions").valueStream().flatMap(question -> question.get("objects").valueStream().map(object -> "{\"question\":\"" + question.get("id").asString() + "\",\"object\":\""
                    + object.get("object").asString() + "\",\"answer\":\"" + (question.get("kind").asString().equals("OLD_BORDER") ? "REMOVE" : "OPEN")
                    + "\"}")).collect(Collectors.joining(","));
        } while (!answers.equals(body));
        var old = question(preview, "OLD_BORDER", NODE).get("objects");
        assertThat(names(old, "object")).containsExactly("n1");
        assertThat(types(old.get(0).get("removes"))).containsExactlyInAnyOrder("BoundaryPoint", "EquivalentInjection", "Terminal", "TieFlow", "Line");
        // The tie flows go away, thus their links are no open links.
        assertThat(preview.get("openLinks")).isEmpty();
        moved(request(TO_SOUTH, FROM_NORTH, selected("s1", "half", "l2", "injection"), ",\"answers\":[" + body + "]"));
        // The node is in its voltage level again.
        assertSame(data(EQ_NORTH), north);
        assertSame(data(EQ_SOUTH), south);
        assertSame(data(EQ_BORDER), border);
    }

    // [utest->dsn~move-border-templates~2]
    @Test
    void theCodesComeFromTheBorderBetweenTheTwoAuthorities() throws Exception {
        loadAll();
        change("PREFIX eu: <http://iec.ch/TC57/CIM100-European#> INSERT DATA { GRAPH <" + EQ_BORDER + "> { " + Stream.of("border-node BB CC", "foreign-node AA AB").map(text -> {
            var parts = text.split(" ");
            return "<" + iri(parts[0]) + "> a cim:ConnectivityNode . <" + iri(parts[0] + "-point") + "> a eu:BoundaryPoint ; eu:BoundaryPoint.ConnectivityNode <" + iri(parts[0])
                    + "> ; eu:BoundaryPoint.fromEndIsoCode \"" + parts[1] + "\" ; eu:BoundaryPoint.toEndIsoCode \"" + parts[2] + "\" ; eu:BoundaryPoint.fromEndNameTso \"" + parts[1]
                    + "\" ; eu:BoundaryPoint.toEndNameTso \"" + parts[2] + "\"";
        }).collect(Collectors.joining(" . ")) + " } }");
        var first = preview(request(FROM_NORTH, TO_SOUTH, selected("s1"), ""));
        var point = preview(request(FROM_NORTH, TO_SOUTH, selected("s1"), more(first, with("FROM_STAYING " + NODE + " BORDER line")))).get("borderPoints").get(0);
        var made = point.get("created").valueStream().filter(item -> item.get("type").asString().endsWith("#BoundaryPoint")).findFirst().orElseThrow();
        assertThat(value(made, "BoundaryPoint.fromEndIsoCode") + value(made, "BoundaryPoint.toEndIsoCode")).isEqualTo("BBCC");
        assertThat(point.get("notes").valueStream().map(JsonNode::asString)).noneMatch(note -> note.contains("country codes"));
    }

    // [utest->dsn~move-border-points~2]
    @Test
    void withoutAResultThePowerIsZeroAndTheUserKnowsIt() throws Exception {
        loadAll();
        var first = preview(request(FROM_NORTH, TO_SOUTH, selected("s1"), ""));
        var preview = preview(request(FROM_NORTH, TO_SOUTH, selected("s1"), more(first, with("FROM_STAYING " + NODE + " BORDER line"))));
        var point = preview.get("borderPoints").get(0);
        assertThat(point.get("notes").valueStream().map(JsonNode::asString)).anyMatch(note -> note.contains("no result of a power flow"));
        assertThat(point.get("created").valueStream().filter(item -> item.get("type").asString().endsWith("#EquivalentInjection"))).hasSize(2)
                .allMatch(item -> Float.parseFloat(value(item, "EquivalentInjection.p")) == 0);
    }

    // [utest->dsn~move-border-points~2]
    @Test
    void theOtherEndOfALineCanBecomeThePoint() throws Exception {
        loadAll(result("line-2 -6 1"));
        change("INSERT DATA { GRAPH <" + EQ_NORTH + "> { <" + iri("busbar") + "> a cim:BusbarSection ; cim:Equipment.EquipmentContainer <" + iri("v1") + "> . <" + iri("busbar-t")
                + "> a cim:Terminal ; cim:Terminal.ConductingEquipment <" + iri("busbar") + "> ; cim:Terminal.ConnectivityNode <" + iri("n1") + "> } }");
        var first = preview(request(FROM_NORTH, TO_SOUTH, selected("s1"), ""));
        var ends = subject(first, "FROM_STAYING", NODE, "line").get("ends");
        assertThat(ends.get(0).get("isBusbar").asBoolean()).isTrue();
        assertThat(ends.get(1).get("isBusbar").asBoolean()).isFalse();
        // The client can answer the question about the far node directly.
        var answers = more(first, with("FROM_STAYING " + NODE + " MOVE line")).replaceFirst("]$", ",{\"question\":\"" + ends.get(1).get("question").asString() + "\",\"object\":\"" + iri("n2")
                + "\",\"answer\":\"BORDER\"}]");
        var preview = preview(request(FROM_NORTH, TO_SOUTH, selected("s1"), answers));
        assertThat(preview.get("isPossible").asBoolean()).as(preview.toString()).isTrue();
        assertThat(preview.get("borderPoints")).hasSize(1);
        assertThat(NAMES.get(preview.get("borderPoints").get(0).get("node").get("object").asString())).isEqualTo("n2");
        assertThat(names(preview.get("objects"), "object")).contains("line", "n1");
    }

    // [utest->dsn~move-border-points~2]
    @Test
    void allLinesAtANodeShareThePoint() throws Exception {
        loadAll();
        change("INSERT DATA { GRAPH <" + EQ_NORTH + "> { <" + iri("twin") + "> a cim:ACLineSegment ; cim:Equipment.EquipmentContainer <" + iri("l1") + "> . <" + iri("twin-1")
                + "> a cim:Terminal ; cim:Terminal.ConductingEquipment <" + iri("twin") + "> ; cim:Terminal.ConnectivityNode <" + iri("n1") + "> . <" + iri("twin-2")
                + "> a cim:Terminal ; cim:Terminal.ConductingEquipment <" + iri("twin") + "> ; cim:Terminal.ConnectivityNode <" + iri("n2") + "> } }");
        var first = preview(request(FROM_NORTH, TO_SOUTH, selected("s1"), ""));
        assertThat(subject(first, "FROM_STAYING", NODE, "line").get("ends").get(0).get("others").valueStream().map(item -> item.get("object").asString())).contains(iri("twin"));
        var body = request(FROM_NORTH, TO_SOUTH, selected("s1"), more(first, with("FROM_STAYING " + NODE + " BORDER line")));
        var preview = preview(body);
        assertThat(preview.get("borderPoints")).hasSize(1);
        assertThat(subject(preview, "FROM_STAYING", NODE, "twin").get("answer").asString()).isEqualTo("BORDER");
        assertThat(preview.get("isPossible").asBoolean()).as(preview.toString()).isTrue();
        // One node cannot be in two boundaries.
        var two = body.replaceFirst("]}$", ",{\"question\":\"" + question(first, "FROM_STAYING", NODE).get("id").asString() + "\",\"object\":\"" + iri("twin")
                + "\",\"answer\":\"BORDER\",\"boundary\":\"" + NEW_BORDER + "\"}]}");
        var rejected = post("/moves/preview", two);
        assertProblem(rejected, 400, "invalid");
        assertThat(rejected.body()).contains("only one boundary");
    }

    // [utest->dsn~move-border-points~2]
    // [utest->dsn~move-commit~3]
    @Test
    void aMoveCanMakeANewBoundary() throws Exception {
        loadAll();
        var before = statements("");
        var first = preview(request(FROM_NORTH, TO_SOUTH, selected("s1"), ""));
        var answers = more(first, with("FROM_STAYING " + NODE + " BORDER line")).replace("\"answer\":\"BORDER\"", "\"answer\":\"BORDER\",\"option\":\"copy\",\"boundary\":\"" + NEW_BORDER + "\"");
        var body = request(FROM_NORTH, TO_SOUTH, selected("s1"), answers);
        var preview = preview(body);
        assertThat(preview.get("borderPoints").get(0).get("isNew").asBoolean()).isTrue();
        assertThat(preview.get("borderPoints").get(0).get("created").valueStream().filter(item -> item.get("isCopy").asBoolean()).map(item -> item.get("name").asString())).contains("v1", "s1");
        var result = moved(body);
        assertThat(objectsIn(EQ_BORDER.replace("border:", "north-south:"))).contains("n1", "v1", "s1");
        // The data of the two sides needs the new boundary now.
        for (var mas : new String[] {NORTH, SOUTH}) {
            var context = context("scenarioTime=" + T1 + mas(mas));
            assertThat(context.get("models").valueStream().map(item -> item.get("mas").asString())).contains(NEW_BORDER);
            assertThat(context.get("missing")).isEmpty();
        }
        undo(result.get("id").asString());
        assertThat(statements("")).isEqualTo(before);
    }

    // [utest->dsn~move-border-points~2]
    @Test
    void aNewBoundaryNeedsACorrectName() throws Exception {
        loadAll();
        var first = preview(request(FROM_NORTH, TO_SOUTH, selected("s1"), ""));
        var answers = more(first, with("FROM_STAYING " + NODE + " BORDER line"));
        for (var name : new String[] {"north-south", "https://example.org/north south", "https://example.org/<x>", NORTH, MoveTestGrid.COMMON}) {
            var response = post("/moves/preview", request(FROM_NORTH, TO_SOUTH, selected("s1"), answers.replace("\"answer\":\"BORDER\"", "\"answer\":\"BORDER\",\"boundary\":\"" + name + "\"")));
            assertProblem(response, 400, "invalid");
            assertThat(response.body()).as(name).contains(name.equals(NORTH) || name.equals(MoveTestGrid.COMMON) ? "already has the name" : "must be a complete address");
        }
    }

    // [utest->dsn~move-border-points~2]
    @Test
    void anIncorrectAnswerGivesAMessage() throws Exception {
        loadAll();
        var first = preview(request(FROM_NORTH, TO_SOUTH, selected("s1"), ""));
        var answers = more(first, with("FROM_STAYING " + NODE + " BORDER line"));
        var response = post("/moves/preview", request(FROM_NORTH, TO_SOUTH, selected("s1"), answers.replace("\"answer\":\"BORDER\"", "\"answer\":\"BORDER\",\"option\":\"none\"")));
        assertProblem(response, 400, "invalid");
        assertThat(response.body()).contains("has no option none");
        // A machine is a part of the grid. Two copies of it would make the grid incorrect.
        assertThat(question(first, "TO_STAYING", "OperationalLimit.OperationalLimitType").get("choices").toString()).contains("COPY");
        var control = preview(request(FROM_NORTH, TO_SOUTH, only("load-t"), ""));
        assertThat(question(control, "TO_STAYING", "Terminal.ConductingEquipment").get("choices").toString()).doesNotContain("COPY");
        assertProblem(post("/moves/preview", request(FROM_NORTH, TO_SOUTH, only("load-t"), more(control, "TO_STAYING Terminal.ConductingEquipment COPY"))), 400, "invalid");
    }

    // [utest->dsn~move-border-templates~2]
    @Test
    void withoutABoundaryOnlyTheGeneralAnswersArePossible() throws Exception {
        load(MoveTestGrid.model("CoreEquipment", NORTH, T1, MoveTestGrid.north()), MoveTestGrid.model("CoreEquipment", SOUTH, T1, MoveTestGrid.south()));
        var preview = preview(request(FROM_NORTH, TO_SOUTH, selected("s1"), ""));
        assertThat(preview.get("boundaries")).isEmpty();
        var question = question(preview, "FROM_STAYING", NODE);
        assertThat(question.get("choices").toString()).isEqualTo("[\"MOVE\",\"OPEN\"]");
        assertThat(question.get("objects").get(0).has("ends")).isFalse();
        assertProblem(post("/moves/preview", request(FROM_NORTH, TO_SOUTH, selected("s1"), more(preview, "FROM_STAYING " + NODE + " BORDER line"))), 400, "invalid");
    }

    // [utest->dsn~move-internal-border~2]
    @Test
    void theUserDecidesAboutTheOldBorder() throws Exception {
        // The south also has an injection at the old boundary point.
        var south = MoveTestGrid.south() + named("EquivalentInjection", "south-injection") + terminal("south-injection-t", "south-injection", "border-node");
        var common = MoveTestGrid.model("CoreEquipment", MoveTestGrid.COMMON, T1, MoveTestGrid.common());
        assertThat(load(zip(common), "application/zip", "kind=common").statusCode()).isEqualTo(201);
        load(MoveTestGrid.model("EquipmentBoundary", BORDER, T1, MoveTestGrid.border()), eq(NORTH, T1, MoveTestGrid.north()), eq(SOUTH, T1, south));
        var before = statements("");
        var first = preview(request(FROM_NORTH, TO_SOUTH, selected("s1"), ""));
        // Without the line, the north still uses the boundary point.
        assertThat(kinds(first)).noneMatch(kind -> kind.startsWith("OLD_BORDER"));
        var answers = with("FROM_STAYING " + NODE + " OPEN line");
        var second = preview(request(FROM_NORTH, TO_SOUTH, selected("s1"), answers(first, answers)));
        var old = question(second, "OLD_BORDER", NODE);
        assertThat(old.get("id").asString()).isEqualTo(OLD_BORDER);
        // The two answers have consequences for a calculation, thus the user must decide.
        assertThat(old.has("usual")).isFalse();
        assertThat(old.get("isAnswered").asBoolean()).isFalse();
        assertThat(second.get("isPossible").asBoolean()).isFalse();
        assertThat(names(old.get("objects"), "object")).containsExactly("border-node");
        assertThat(names(old.get("objects").get(0).get("removes"), "object")).containsExactlyInAnyOrder("injection", "injection-t", iri("south-injection"), iri("south-injection-t"));
        assertThat(preview(request(FROM_NORTH, TO_SOUTH, selected("s1"), more(first, "KEEP", answers))).get("isPossible").asBoolean()).isTrue();

        var remove = more(first, "REMOVE", answers);
        var body = request(FROM_NORTH, TO_SOUTH, selected("s1"), remove);
        // The boundary contained only this point. Now it is empty, and nobody needs it.
        assertThat(preview(body).get("emptied").valueStream().map(JsonNode::asString)).containsExactly(EQ_BORDER);
        var result = moved(body);
        // The two halves of the line stay two halves.
        assertThat(objectsIn(EQ_SOUTH)).contains("half", "south-half", "border-node", "border-line").doesNotContain("injection", iri("south-injection"));
        var context = context("scenarioTime=" + T1 + mas(NORTH) + mas(SOUTH));
        assertThat(context.get("missing")).as(context.toString()).isEmpty();
        assertThat(context.get("models").valueStream().map(item -> item.get("mas").asString())).doesNotContain(BORDER);
        undo(result.get("id").asString());
        assertThat(statements("")).isEqualTo(before);
    }

    // [utest->dsn~move-border-points~2]
    // [utest->dsn~move-times~2]
    @Test
    void theLaterTimesGetTheSamePoint() throws Exception {
        loadAll(eq(NORTH, T2, MoveTestGrid.north()), eq(SOUTH, T2, MoveTestGrid.south()));
        var first = preview(request(FROM_NORTH, TO_SOUTH, selected("s1"), ""), "?scenarioTime=" + T1);
        var body = request(FROM_NORTH, TO_SOUTH, selected("s1"), more(first, with("FROM_STAYING " + NODE + " BORDER line")));
        var preview = preview(body, "?scenarioTime=" + T1);
        assertThat(preview.get("times")).hasSize(2);
        assertThat(preview.get("isPossible").asBoolean()).as(preview.toString()).isTrue();
        var response = post("/moves?scenarioTime=" + T1, body, "If-Match", "\"" + preview.get("commit").asString() + "\"");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        var injection = preview.get("borderPoints").get(0).get("created").valueStream().filter(item -> item.get("type").asString().endsWith("#EquivalentInjection") && item.get("mas").asString().equals(SOUTH))
                .findFirst().orElseThrow().get("object").asString();
        var time = query("SELECT ?g { GRAPH ?g { ?s ?p ?o } FILTER(STRSTARTS(STR(?g), 'cgmes:model:EQ:example.org_south')) } GROUP BY ?g", "").lines().skip(1).toList();
        assertThat(time).hasSize(2);
        for (var graph : time) {
            assertThat(objectsIn(graph)).contains("b1", injection).doesNotContain("n1");
        }
        assertThat(JsonMapper.shared().readTree(response.body()).get("message").asString()).startsWith("Move ");
    }
}
