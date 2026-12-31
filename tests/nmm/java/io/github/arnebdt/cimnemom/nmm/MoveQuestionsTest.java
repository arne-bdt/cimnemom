package io.github.arnebdt.cimnemom.nmm;

import static io.github.arnebdt.cimnemom.nmm.MoveTestGrid.BORDER;
import static io.github.arnebdt.cimnemom.nmm.MoveTestGrid.COMMON;
import static io.github.arnebdt.cimnemom.nmm.MoveTestGrid.iri;
import static io.github.arnebdt.cimnemom.nmm.MoveTestGrid.named;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The questions, the messages and the open links of a move. */
class MoveQuestionsTest extends MoveTestBase {

    private static final String CIM = "http://iec.ch/TC57/CIM100#";
    private static final String BORDER_GRAPH = "cgmes:boundary:EQ:example.org_border:20260101T003000Z";
    private static final String COMMON_GRAPH = "cgmes:common:EQ:example.org_common:20260101T003000Z";
    private static final String WEST = "http://example.org/west";
    private static final String CONTAINER = "ConnectivityNode.ConnectivityNodeContainer";

    private void insert(String graph, String statements) throws Exception {
        change("INSERT DATA { GRAPH <" + graph + "> { " + statements + " } }");
    }

    private static String about(String name, String more) {
        return "<" + iri(name) + "> " + more + " . ";
    }

    private static String link(String property, String target) {
        return "cim:" + property + " <" + iri(target) + ">";
    }

    private static List<String> problems(JsonNode preview) {
        return preview.get("problems").valueStream().map(item -> item.get("kind").asString()).toList();
    }

    private static List<String> objects(JsonNode question) {
        return names(question.get("objects"), "object");
    }

    private JsonNode links(String... names) throws Exception {
        var response = post("/moves/links", "{\"objects\":[" + Stream.of(names).map(name -> "\"" + iri(name) + "\"").collect(Collectors.joining(",")) + "]}");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return JsonMapper.shared().readTree(response.body());
    }

    private static List<String> ends(JsonNode links) {
        return links.valueStream().map(link -> NAMES.get(link.get("object").asString()) + " " + NAMES.get(link.get("target").asString())).sorted().toList();
    }

    // [utest->dsn~move-limits~2]
    @Test
    void anObjectWithVeryManyUsersCanMoveAlone() throws Exception {
        loadAll();
        // The limits of this test are 60 objects, and 20 users one by one.
        insert(EQ_NORTH, IntStream.range(0, 80).mapToObj(i -> about("many" + i, "a cim:Substation ; " + link("Substation.Region", "region"))).collect(Collectors.joining()));
        var body = request(FROM_NORTH, TO_SOUTH, only("region") + "," + only("s1"), "");
        var preview = preview(body);
        var question = question(preview, "FROM_STAYING", "Substation.Region");
        assertThat(question.get("count").asInt()).isEqualTo(81);
        assertThat(question.get("objects")).hasSize(10);
        assertThat(question.get("choices").toString()).isEqualTo("[\"OPEN\"]");
        // One answer for the complete question is necessary, because the list does not contain all objects.
        var first = question.get("objects").valueStream().map(item -> "{\"question\":\"" + question.get("id").asString() + "\",\"answer\":\"OPEN\",\"object\":\"" + item.get("object").asString() + "\"}")
                .collect(Collectors.joining(","));
        assertThat(question(preview(request(FROM_NORTH, TO_SOUTH, only("region") + "," + only("s1"), ",\"answers\":[" + first + "]")), "FROM_STAYING", "Substation.Region").get("isAnswered").asBoolean())
                .isFalse();
        var answered = preview(request(FROM_NORTH, TO_SOUTH, only("region") + "," + only("s1"), answers(preview, "FROM_STAYING Substation.Region OPEN", "FROM_STAYING VoltageLevel.Substation OPEN",
                "FROM_STAYING Equipment.EquipmentContainer OPEN", "TO_STAYING SubGeographicalRegion.Region OPEN")));
        assertThat(answered.get("isPossible").asBoolean()).as(answered.toString()).isTrue();
        // All substations, the voltage level, the transformer and the link to the country.
        assertThat(answered.get("openLinkCount").asInt()).isEqualTo(84);
        assertThat(answered.get("openLinks").size()).isEqualTo(13);
    }

    // [utest->dsn~move-links~5]
    // [utest->dsn~move-limits~2]
    @Test
    void theObjectsThatStayDoNotCountAsMovedObjects() throws Exception {
        loadAll();
        // Each breaker has more parts than the limit permits together, but no part of them is a connection.
        insert(EQ_NORTH, IntStream.range(0, 15).mapToObj(i -> about("sw" + i, "a cim:Breaker") + about("swt" + i, "a cim:Terminal ; " + link("Terminal.ConductingEquipment", "sw" + i) + " ; "
                + link("Terminal.ConnectivityNode", "n1")) + IntStream.range(0, 6).mapToObj(k -> about("sws" + i + "-" + k, "a cim:OperationalLimitSet ; " + link("OperationalLimitSet.Terminal", "swt" + i)))
                .collect(Collectors.joining())).collect(Collectors.joining()));
        // Each class has a question of its own.
        var users = preview(request(FROM_NORTH, TO_SOUTH, only("n1"), "")).get("questions").valueStream()
                .filter(item -> item.get("kind").asString().equals("FROM_STAYING") && item.path("property").asString().endsWith("Terminal.ConnectivityNode"))
                .flatMap(item -> item.get("objects").valueStream()).toList();
        assertThat(users.stream().filter(item -> item.get("type").asString().endsWith("#Breaker")).map(item -> item.get("object").asString()))
                .contains(IntStream.range(0, 15).mapToObj(i -> iri("sw" + i)).toArray(String[]::new));
        assertThat(users.stream().filter(item -> !item.get("isInside").asBoolean()).map(item -> NAMES.get(item.get("object").asString()))).containsExactlyInAnyOrder("line", "half");
    }

    // [utest->dsn~move-proposals~2]
    @Test
    void theAnswerForAllUsesOnlySureReplacements() throws Exception {
        loadAll();
        change("DELETE WHERE { GRAPH <" + EQ_SOUTH + "> { <" + iri("south-patl") + "> cim:IdentifiedObject.name ?n } }");
        insert(EQ_NORTH, about("n3", "a cim:ConnectivityNode ; cim:IdentifiedObject.name 'other' ; " + link(CONTAINER, "v2")) + about("b1-t2", "a cim:Terminal ; "
                + link("Terminal.ConductingEquipment", "b1") + " ; " + link("Terminal.ConnectivityNode", "n2")) + about("b1-t3", "a cim:Terminal ; " + link("Terminal.ConductingEquipment", "b1") + " ; "
                + link("Terminal.ConnectivityNode", "n3")));
        insert(EQ_SOUTH, about("south-node", "a cim:ConnectivityNode ; cim:IdentifiedObject.name 'something'") + about("south-n2", "a cim:ConnectivityNode ; cim:IdentifiedObject.name 'n2'"));
        var preview = preview(request(FROM_NORTH, TO_SOUTH, selected("s1"), ""));
        var nodes = question(preview, "TO_STAYING", "Terminal.ConnectivityNode");
        assertThat(objects(nodes)).containsExactlyInAnyOrder("n2", iri("n3"));
        assertThat(nodes.get("objects").valueStream().flatMap(item -> item.get("proposals").valueStream()).filter(item -> item.get("isSure").asBoolean())
                .map(item -> item.get("name").asString())).containsExactly("n2");
        var answered = preview(request(FROM_NORTH, TO_SOUTH, selected("s1"), answers(preview, "TO_STAYING Terminal.ConnectivityNode USE", "TO_STAYING ConformLoad.LoadGroup USE",
                "TO_STAYING OperationalLimit.OperationalLimitType USE")));
        var decided = question(answered, "TO_STAYING", "Terminal.ConnectivityNode");
        assertThat(decided.get("isAnswered").asBoolean()).isFalse();
        for (var item : decided.get("objects")) {
            boolean isSure = item.get("name").asString().equals("n2");
            assertThat(item.has("answer")).isEqualTo(isSure);
            assertThat(item.has("use")).isEqualTo(isSure);
        }
        // The group has no name and no value in common. All values of the type of the limit are equal, but the name is absent.
        assertThat(question(answered, "TO_STAYING", "ConformLoad.LoadGroup").get("isAnswered").asBoolean()).isFalse();
        assertThat(question(answered, "TO_STAYING", "OperationalLimit.OperationalLimitType").get("objects").get(0).get("use").asString()).isEqualTo(iri("south-patl"));
    }

    // [utest->dsn~move-proposals~2]
    @Test
    void twoObjectsBecomeOneOnlyWithAMessage() throws Exception {
        loadAll();
        insert(EQ_NORTH, about("n3", "a cim:ConnectivityNode ; cim:IdentifiedObject.name 'n2' ; " + link(CONTAINER, "v2")) + about("b1-t2", "a cim:Terminal ; "
                + link("Terminal.ConductingEquipment", "b1") + " ; " + link("Terminal.ConnectivityNode", "n2")) + about("b1-t3", "a cim:Terminal ; " + link("Terminal.ConductingEquipment", "b1") + " ; "
                + link("Terminal.ConnectivityNode", "n3")));
        insert(EQ_SOUTH, about("south-node", "a cim:ConnectivityNode ; cim:IdentifiedObject.name 'n2'"));
        var preview = preview(request(FROM_NORTH, TO_SOUTH, selected("s1"), ""));
        var nodes = question(preview, "TO_STAYING", "Terminal.ConnectivityNode").get("objects");
        assertThat(nodes).hasSize(2);
        // The object with the same name comes first for both nodes. But it is not a sure replacement for one of them.
        assertThat(nodes.valueStream().map(item -> item.get("proposals").get(0).get("object").asString())).containsOnly(iri("south-node"));
        assertThat(nodes.valueStream().flatMap(item -> item.get("proposals").valueStream())).noneMatch(item -> item.get("isSure").asBoolean());
        var one = answers(preview, "TO_STAYING Terminal.ConnectivityNode USE n2 south-node");
        assertThat(question(preview(request(FROM_NORTH, TO_SOUTH, selected("s1"), one)), "TO_STAYING", "Terminal.ConnectivityNode").get("objects").valueStream()).noneMatch(item -> item.has("joined"));
        var both = question(preview(request(FROM_NORTH, TO_SOUTH, selected("s1"), answers(preview, "TO_STAYING Terminal.ConnectivityNode USE n2 south-node",
                "TO_STAYING Terminal.ConnectivityNode USE n3 south-node"))), "TO_STAYING", "Terminal.ConnectivityNode");
        assertThat(both.get("isAnswered").asBoolean()).isTrue();
        assertThat(both.get("objects").valueStream().map(item -> item.get("joined").get(0).get("object").asString())).containsExactlyInAnyOrder(iri("n2"), iri("n3"));
    }

    // [utest->dsn~move-proposals~2]
    @Test
    void aLineOfTheBoundaryCanBeTheNewContainerOfANode() throws Exception {
        loadAll();
        var target = place("boundary", BORDER);
        var preview = preview(request(FROM_NORTH, target, selected("n1"), ""));
        var question = question(preview, "TO_STAYING", CONTAINER);
        assertThat(question.get("range").asString()).isEqualTo(CIM + "ConnectivityNodeContainer");
        var proposal = question.get("objects").get(0).get("proposals").get(0);
        assertThat(NAMES.get(proposal.get("object").asString()) + " " + proposal.get("type").asString() + " " + proposal.get("isSure").asBoolean()).isEqualTo("border-line " + CIM + "Line false");
        moved(request(FROM_NORTH, target, selected("n1"), answers(preview, "TO_STAYING " + CONTAINER + " USE v1 border-line")));
        assertThat(query("SELECT ?c { GRAPH <" + BORDER_GRAPH + "> { <" + iri("n1") + "> <" + CIM + CONTAINER + "> ?c } }", "")).isEqualTo("c\n" + iri("border-line") + "\n");
        // The property does not permit a node as the container.
        assertProblem(post("/moves/preview", request(FROM_NORTH, target, selected("n2"), answers(preview(request(FROM_NORTH, target, selected("n2"), "")), "TO_STAYING " + CONTAINER + " USE v2 border-node"))),
                400, "invalid");
    }

    // [utest->dsn~move-links~5]
    @Test
    void theUserSeesTheLinksOfOtherAuthorities() throws Exception {
        loadAll();
        insert(COMMON_GRAPH, about("n9", "a cim:ConnectivityNode ; cim:IdentifiedObject.name 'n9'"));
        insert(EQ_SOUTH, IntStream.range(0, 12).mapToObj(i -> about("far" + i, "a cim:Breaker ; cim:IdentifiedObject.name 'far'") + about("far-t" + i, "a cim:Terminal ; "
                + link("Terminal.ConductingEquipment", "far" + i) + " ; " + link("Terminal.ConnectivityNode", "n9"))).collect(Collectors.joining()));
        var body = request(place("common", COMMON), FROM_NORTH, selected("n9"), "");
        var preview = preview(body);
        var question = question(preview, "FROM_OTHERS", "Terminal.ConnectivityNode");
        assertThat(question.get("objects").get(0).get("links").asInt()).isEqualTo(12);
        assertThat(preview.get("openLinkCount").asInt()).isZero();
        var answered = preview(request(place("common", COMMON), FROM_NORTH, selected("n9"), answers(preview, "FROM_OTHERS Terminal.ConnectivityNode OPEN")));
        assertThat(answered.get("openLinkCount").asInt()).isEqualTo(12);
        assertThat(answered.get("openLinks")).hasSize(10);
        var link = answered.get("openLinks").get(0);
        assertThat(link.get("equipment").get("name").asString()).isEqualTo("far");
        assertThat(link.get("graph").asString()).isEqualTo(EQ_SOUTH);
        assertThat(link.get("targetName").asString()).isEqualTo("n9");
    }

    // [utest->dsn~move-links~5]
    @Test
    void anObjectOfAThirdPlaceGivesAMessageOrAQuestion() throws Exception {
        loadAll(MoveTestGrid.model("CoreEquipment", WEST, T1, named("GeographicalRegion", "country") + named("Breaker", "b1") + named("BaseVoltage", "base")));
        // Nothing changes for the breaker: it is in two grids before and after the move.
        var preview = preview(request(FROM_NORTH, TO_SOUTH, selected("s1"), ""));
        assertThat(kinds(preview)).noneMatch(kind -> kind.startsWith("SHARED"));
        assertThat(preview.get("alsoIn").size()).isEqualTo(1);
        assertThat(preview.get("alsoIn").get(0).get("graph").asString()).isEqualTo(EQ_NORTH.replace("north", "west"));
        assertThat(preview.get("alsoIn").get(0).get("objects").asInt()).isEqualTo(1);
        assertThat(preview.get("alsoIn").get(0).get("example").get("name").asString()).isEqualTo("b1");
        // The base voltage leaves the common data. Then two grids contain it.
        var shared = question(preview(request(place("common", COMMON), FROM_NORTH, selected("base"), "")), "SHARED", "BaseVoltage");
        assertThat(shared.get("objects").get(0).get("places").toString()).isEqualTo("[\"" + EQ_NORTH.replace("north", "west") + "\"]");
        // The operating data of a different grid only adds values.
        assertThat(preview(request(FROM_NORTH, place("common", COMMON), selected("country"), "")).get("alsoIn").size()).isEqualTo(1);
    }

    // [utest->dsn~move-schemas~3]
    @Test
    void anAuthorityGetsOnlyObjectsOfItsProfiles() throws Exception {
        loadAll();
        insert(COMMON_GRAPH, about("strange", "a cim:StrangeThing ; cim:StrangeThing.value '1'"));
        var strange = preview(request(place("common", COMMON), FROM_NORTH, selected("strange"), ""));
        assertThat(problems(strange)).containsExactly("PROFILE");
        assertThat(strange.get("problems").get(0).get("names").toString()).contains("StrangeThing\"", "StrangeThing.value");
        assertThat(problems(preview(request(place("common", COMMON), FROM_NORTH, selected("base"), "")))).isEmpty();
    }

    // [utest->dsn~move-schemas~3]
    @Test
    void aGridNeedsDataForTheObjectsOfABoundary() throws Exception {
        loadAll(MoveTestGrid.model("SteadyStateHypothesis", WEST, T1, MoveTestGrid.about("Breaker", "b1", "Switch.open=true")));
        assertThat(problems(preview(request(place("common", COMMON), place("grid", WEST), selected("base"), "")))).containsExactly("NO_DATA");
    }

    // [utest->dsn~move-effects~2]
    @Test
    void theUserKnowsThatTheSourceIsEmpty() throws Exception {
        loadAll();
        assertThat(preview(request(FROM_NORTH, TO_SOUTH, selected("s1"), "")).get("emptied")).isEmpty();
        var body = request(place("common", COMMON), FROM_NORTH, selected("base"), "");
        assertThat(preview(body).get("emptied").toString()).isEqualTo("[\"" + COMMON_GRAPH + "\"]");
        moved(body);
        assertProblem(post("/moves/preview", request(FROM_NORTH, place("common", COMMON), selected("base"), "")), 404, "not_found");
    }

    // [utest->dsn~move-links~5]
    @Test
    void theValuesHaveNamesAndTheLinksOfTheTargetStay() throws Exception {
        loadAll();
        insert(EQ_SOUTH, about("s1", "a cim:Substation ; cim:IdentifiedObject.name 's1' ; " + link("Substation.Region", "south-region")));
        var plain = request(FROM_NORTH, TO_SOUTH, selected("s1"), "");
        var preview = preview(plain);
        var value = question(preview, "VALUE", "Substation.Region").get("objects").get(0);
        assertThat(value.get("source").get(0).get("name").asString() + " " + value.get("target").get(0).get("name").asString()).isEqualTo("region south-region");
        assertThat(value.get("target").get(0).get("type").asString()).isEqualTo(CIM + "SubGeographicalRegion");
        // Without the decision for the value of the source, the link to the region does not go to the target.
        assertThat(kinds(preview)).noneMatch(kind -> kind.startsWith("TO_STAYING Substation.Region"));
        var target = preview(request(FROM_NORTH, TO_SOUTH, selected("s1"), answers(preview, "VALUE Substation.Region TARGET")));
        assertThat(kinds(target)).noneMatch(kind -> kind.startsWith("TO_STAYING Substation.Region"));
        var source = preview(request(FROM_NORTH, TO_SOUTH, selected("s1"), answers(preview, "VALUE Substation.Region SOURCE")));
        assertThat(kinds(source)).contains("TO_STAYING Substation.Region: region");
    }

    // [utest->dsn~move-links~5]
    @Test
    void anOpenLinkShowsTheEquipmentOfATerminal() throws Exception {
        loadAll();
        var plain = preview(request(FROM_NORTH, TO_SOUTH, selected("b1"), ""));
        // The node stays, and the user knows the breaker and not its terminal.
        assertThat(question(plain, "TO_STAYING", "Terminal.ConnectivityNode").get("objects").get(0).get("moved").toString()).isEqualTo("[\"" + iri("b1") + "\"]");
        var open = preview(request(FROM_NORTH, TO_SOUTH, selected("b1"), answers(plain, "TO_STAYING Terminal.ConnectivityNode OPEN")));
        assertThat(open.get("openLinks").get(0).get("equipment").get("name").asString()).isEqualTo("b1");
    }

    // [utest->dsn~move-open-links~1]
    @Test
    void eachUserSeesTheOpenLinksAfterTheMove() throws Exception {
        loadAll();
        assertThat(links("s1", "n1", "b1", "b1-t", "half", "country").get("count").asInt()).isZero();
        moved(open(FROM_NORTH, TO_SOUTH));
        var found = links(SUBSTATION.toArray(String[]::new));
        assertThat(ends(found.get("links"))).containsExactly("b1-limit patl", "control b1-t", "half-1 n1", "line-1 n1", "load group", "s1 region");
        assertThat(found.get("count").asInt()).isEqualTo(6);
        assertThat(found.get("isLimited").asBoolean()).isFalse();
        var line = found.get("links").valueStream().filter(link -> link.get("object").asString().equals(iri("line-1"))).findFirst().orElseThrow();
        assertThat(line.get("equipment").get("name").asString() + " " + line.get("targetName").asString() + " " + line.get("graph").asString()).isEqualTo("line n1 " + EQ_NORTH);
        // A link to common data or from a grid to a boundary is usual.
        assertThat(links("base", "border-node", "half-2").get("count").asInt()).isZero();
        for (var body : List.of("{}", "{\"objects\":[]}", "{\"objects\":[null]}", "{\"objects\":[\"a b\"]}")) {
            assertProblem(post("/moves/links", body), 400, "invalid");
        }
        assertProblem(post("/moves/links?start=EQ", "{\"objects\":[\"" + iri("s1") + "\"]}"), 400, "invalid");
        assertProblem(post("/moves/links", "{\"objects\":[" + IntStream.range(0, 61).mapToObj(i -> "\"" + iri("x" + i) + "\"").collect(Collectors.joining(",")) + "]}"), 413, "too_large");
    }

    /** The number of the links is correct, also if the list is shorter. */
    // [utest->dsn~move-open-links~1]
    @Test
    void theListOfTheOpenLinksHasALimit() throws Exception {
        loadAll();
        insert(EQ_SOUTH, IntStream.range(0, 30).mapToObj(i -> about("cut" + i, "a cim:Terminal ; " + link("Terminal.ConnectivityNode", "n1"))).collect(Collectors.joining()));
        var found = links("n1");
        assertThat(found.get("count").asInt()).isEqualTo(30);
        assertThat(found.get("links")).hasSize(20);
    }
}
