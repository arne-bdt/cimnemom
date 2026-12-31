package io.github.arnebdt.cimnemom.nmm;

import static io.github.arnebdt.cimnemom.nmm.MoveTestGrid.named;
import static io.github.arnebdt.cimnemom.nmm.MoveTestGrid.uuid;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/** A move needs the permissions for the two places, for each profile. */
class MovePermissionTest extends PermissionTestBase {

    private static final String BODY = MoveTest.request(MoveTest.FROM_NORTH, MoveTest.TO_SOUTH, MoveTest.selected("s1"), "");
    private static final String BOTH = entry("user:anna", "*", "EQ", ALL, false);
    private static final String BASE = entry("user:boss", "*", "*", ALL, true) + "," + entry("user:boss", "*", "OP", ALL, true);

    @DynamicPropertySource
    static void internal(DynamicPropertyRegistry registry) {
        registry.add("nmm.internal-profiles", () -> "OP");
    }

    private static String mas(String mas, String operations) {
        return entry("user:anna", "*", "EQ", operations, false).replace("\"mas\":\"*\"", "\"mas\":\"" + mas + "\"");
    }

    @BeforeEach
    void loadGrids() throws Exception {
        grant(entries(BASE, BOTH));
        token = BOSS;
        load(MoveTestGrid.model("CoreEquipment", NORTH, T1, named("Substation", "s1") + named("Breaker", "b1", "Equipment.EquipmentContainer>s1") + named("Substation", "s2")
                        + named("Breaker", "b2", "Equipment.EquipmentContainer>s2")),
                MoveTestGrid.model("CoreEquipment", SOUTH, T1, named("Substation", "s3")),
                MoveTestGrid.model("SteadyStateHypothesis", NORTH, T1, MoveTestGrid.about("Breaker", "b2", "Switch.open=true"), uuid("CoreEquipment" + NORTH + T1)));
        assertThat(branch(ANNA, "work").statusCode()).isEqualTo(201);
    }

    private JsonNode preview(String user) throws Exception {
        return json(as(user, "POST", "/" + dataset + "/moves/preview?branch=work", BODY, "Content-Type", JSON));
    }

    private HttpResponse<String> move(String user) throws Exception {
        return as(user, "POST", "/" + dataset + "/moves?branch=work", BODY, "Content-Type", JSON, "If-Match", "\"" + preview(user).get("commit").asString() + "\"");
    }

    // [utest->dsn~move-rights~2]
    @Test
    void theTwoSidesNeedAPermission() throws Exception {
        for (var grants : new String[] {mas(NORTH, ALL) + "," + mas(SOUTH, "[\"READ\"]"), mas(NORTH, "[\"READ\",\"CREATE\",\"UPDATE\"]") + "," + mas(SOUTH, ALL)}) {
            grant(entries(BASE, grants));
            var preview = preview(ANNA);
            assertThat(preview.get("isPossible").asBoolean()).isFalse();
            var problem = preview.get("problems").get(0);
            boolean isTarget = grants.contains("[\"READ\"]");
            assertThat(problem.get("kind").asString()).isEqualTo("RIGHTS");
            assertThat(problem.get("operations").toString()).isEqualTo(isTarget ? "[\"CREATE\"]" : "[\"DELETE\"]");
            assertThat(problem.get("graph").asString()).isEqualTo(isTarget ? OPEN.replace("north", "south") : OPEN);
            assertDenied(move(ANNA));
        }
        grant(entries(BASE, BOTH));
        assertThat(json(as(ANNA, "GET", "/" + dataset + "/moves/targets?branch=work", null)).get(1).get("creating").toString()).isEqualTo("[\"EQ\"]");
        assertThat(move(ANNA).statusCode()).isEqualTo(201);
    }

    // [utest->dsn~move-rights~2]
    @Test
    void aReaderSeesThePreviewButCannotMove() throws Exception {
        grant(entries(BASE, BOTH, entry("user:rita", "*", "EQ", "[\"READ\"]", false)));
        assertThat(preview(READER).get("problems")).hasSize(2);
        assertDenied(move(READER));
        assertThat(json(as(READER, "GET", "/" + dataset + "/moves/targets", null)).get(0).get("creating")).isEmpty();
    }

    // [utest->dsn~move-rights~2]
    @Test
    void hiddenDataStopsTheMoveWithoutItsContent() throws Exception {
        // The operating data of the other substation is not a problem.
        assertThat(preview(ANNA).get("isPossible").asBoolean()).isTrue();
        assertThat(preview(ANNA).get("isLimited").asBoolean()).isFalse();
        assertThat(update(BOSS, "work", "INSERT DATA { GRAPH <" + SECRET + "> { <" + MoveTestGrid.iri("b1") + "> <http://iec.ch/TC57/CIM100#Switch.open> \"top secret\" } }").statusCode()).isEqualTo(201);
        var preview = preview(ANNA);
        assertThat(preview.get("problems").get(0).get("kind").asString()).isEqualTo("HIDDEN");
        assertThat(preview.get("isLimited").asBoolean()).isTrue();
        assertThat(preview.toString()).doesNotContain("SSH", "top secret");
        assertDenied(move(ANNA));
        assertThat(preview(BOSS).get("isPossible").asBoolean()).isTrue();

        // This data stays in a move to the common data. Thus the user can move the object, but gets a hint.
        token = BOSS;
        var common = MoveTestGrid.model("CoreEquipment", MoveTestGrid.COMMON, T1, MoveTestGrid.common());
        assertThat(load(zip(common), "application/zip", "kind=common").statusCode()).isEqualTo(201);
        assertThat(merge(BOSS, "main", "work").statusCode()).isBetween(200, 201);
        assertThat(update(BOSS, "work", "INSERT DATA { GRAPH <" + SECRET + "> { <" + MoveTestGrid.iri("s2") + "> <http://iec.ch/TC57/CIM100#Substation.test> \"top secret\" } }").statusCode())
                .isEqualTo(201);
        var body = MoveTest.request(MoveTest.FROM_NORTH, MoveTest.place("common", MoveTestGrid.COMMON), MoveTest.selected("s2"), "");
        var shared = json(as(ANNA, "POST", "/" + dataset + "/moves/preview?branch=work", body, "Content-Type", JSON));
        assertThat(shared.get("problems")).isEmpty();
        assertThat(shared.get("isPossible").asBoolean()).isTrue();
        assertThat(shared.get("isLimited").asBoolean()).isTrue();
    }

    // [utest->dsn~move-rights~2]
    @Test
    void anInternalProfileNeedsAnEntryWithItsName() throws Exception {
        token = BOSS;
        load(MoveTestGrid.model("Operation", NORTH, T1, MoveTestGrid.about("Breaker", "b1", "IdentifiedObject.description=" + UUID.randomUUID()), uuid("CoreEquipment" + NORTH + T1)));
        assertThat(merge(BOSS, "main", "work").statusCode()).isBetween(200, 201);
        grant(entries(BASE, entry("user:anna", "*", "*", ALL, false)));
        var problems = preview(ANNA).get("problems");
        assertThat(problems.valueStream().map(problem -> problem.get("kind").asString())).containsOnly("RIGHTS").hasSize(2);
        assertThat(problems.toString()).contains("The profile OP is internal");
        assertDenied(move(ANNA));
        assertThat(move(BOSS).statusCode()).isEqualTo(201);
    }

    // [utest->dsn~move-rights~2]
    @Test
    void aNewBoundaryPointNeedsThePermissionForTheBoundary() throws Exception {
        token = BOSS;
        load(MoveTestGrid.model("EquipmentBoundary", MoveTestGrid.BORDER, T2, MoveTestGrid.border()), MoveTestGrid.model("CoreEquipment", NORTH, T2, MoveTestGrid.north()),
                MoveTestGrid.model("CoreEquipment", SOUTH, T2, MoveTestGrid.south()));
        // The grids do not name the boundary, thus the user must select it.
        var base = MoveTest.request(MoveTest.FROM_NORTH, MoveTest.TO_SOUTH, MoveTest.selected("s1"), "");
        var question = MoveTest.question(json(as(BOSS, "POST", "/" + dataset + "/moves/preview", base, "Content-Type", JSON)), "FROM_STAYING", "Terminal.ConnectivityNode");
        assertThat(question.get("choices").toString()).contains("BORDER");
        var body = base.replaceFirst("}$", ",\"answers\":[{\"question\":\"" + question.get("id").asString() + "\",\"object\":\"" + MoveTestGrid.iri("line") + "\",\"answer\":\"BORDER\",\"boundary\":\""
                + MoveTestGrid.BORDER + "\"}]}");
        var grids = mas(NORTH, ALL) + "," + mas(SOUTH, ALL);
        grant(entries(BASE, grids, mas(MoveTestGrid.BORDER, "[\"READ\"]")));
        var problems = json(as(ANNA, "POST", "/" + dataset + "/moves/preview", body, "Content-Type", JSON)).get("problems");
        assertThat(problems.valueStream()).as(problems.toString()).allMatch(problem -> problem.has("graph"));
        assertThat(problems.valueStream().filter(problem -> problem.get("graph").asString().startsWith("cgmes:boundary:"))).hasSize(1).allSatisfy(problem -> {
            assertThat(problem.get("kind").asString()).isEqualTo("RIGHTS");
            assertThat(problem.get("operations").toString()).isEqualTo("[\"CREATE\"]");
        });
        // A user who cannot read the boundary gets no such answer.
        grant(entries(BASE, grids));
        var hidden = json(as(ANNA, "POST", "/" + dataset + "/moves/preview", base, "Content-Type", JSON));
        assertThat(hidden.get("boundaries")).isEmpty();
        assertThat(MoveTest.question(hidden, "FROM_STAYING", "Terminal.ConnectivityNode").get("choices").toString()).doesNotContain("BORDER");
    }
}
