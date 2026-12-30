package io.github.arnebdt.cimnemom.nmm.delivery;

import io.github.arnebdt.cimnemom.nmm.delivery.Overviews.Item;
import io.github.arnebdt.cimnemom.nmm.delivery.SetRules.Draft;
import io.github.arnebdt.cimnemom.nmm.delivery.SetRules.Result;
import io.github.arnebdt.cimnemom.nmm.delivery.SetRules.Status;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SetRulesTest {

    private static final Instant DAY = Instant.parse("2026-01-01T00:00:00Z");
    private static final Duration HOUR = Duration.ofHours(1);
    private static final String NORTH = "north";
    private static final List<String> NEEDS = List.of("EQ", "SSH", "TP");

    private final Map<String, DeliveredModel> known = new HashMap<>();
    private final List<DeliveredModel> own = new ArrayList<>();
    private long number;

    private static Instant at(double hours) {
        return DAY.plusSeconds((long) (hours * 3600));
    }

    private DeliveredModel add(boolean isOwn, String id, boolean isDifference, String profile, Instant start, Instant end, int created, boolean isConflict, List<String> needs, String... bases) {
        var model = new DeliveredModel(++number, id, isDifference, profile == null ? null : NORTH, profile, profile == null ? List.of() : List.of(profile), start, end,
                DAY.minusSeconds(3600).plusSeconds(created), isConflict, needs, List.of(bases));
        known.put(id, model);
        if (isOwn) {
            own.add(model);
        }
        return model;
    }

    private DeliveredModel full(String id, String profile, double start, String... needs) {
        return add(true, id, false, profile, at(start), null, 0, false, List.of(needs));
    }

    private DeliveredModel earlier(String id, String profile, String... needs) {
        return add(false, id, false, profile, at(-100), null, 0, false, List.of(needs));
    }

    private SetRules rules() {
        return new SetRules(List.of("EQ", "EQBD", "TPBD"), known);
    }

    private List<String> drafts(Duration longest) {
        return rules().drafts(own, longest).stream().map(draft -> hours(draft.start()) + "-" + hours(draft.end()) + " " + String.join(",", draft.chosen().stream().map(DeliveredModel::identifier).toList()))
                .toList();
    }

    private static double hours(Instant time) {
        return Duration.between(DAY, time).toMinutes() / 60.0;
    }

    private Result examine(DeliveredModel... chosen) {
        return rules().examine(List.of(chosen), NEEDS);
    }

    // [utest->dsn~archive-sets~1]
    @Test
    void makesOneSetForEachTime() {
        for (int i = 0; i < 3; i++) {
            full("s" + i, "SSH", i + 0.5);
            full("t" + i, "TP", i + 0.5);
        }
        full("e", "EQ", 0);
        assertThat(drafts(HOUR)).containsExactly("0.5-1.5 s0,t0", "1.5-2.5 s1,t1", "2.5-3.5 s2,t2");
    }

    // [utest->dsn~archive-sets~1]
    @Test
    void combinesDifferentTimeSteps() {
        for (int i = 0; i < 4; i++) {
            full("s" + i, "SSH", i / 4.0);
        }
        full("t", "TP", 0);
        assertThat(drafts(HOUR)).containsExactly("0.0-0.25 s0,t", "0.25-0.5 s1,t", "0.5-0.75 s2,t", "0.75-1.0 s3,t");
    }

    // [utest->dsn~archive-sets~1]
    @Test
    void aMissingTimeDoesNotGetTheDataOfTheTimeBefore() {
        for (int i : List.of(0, 1, 3)) {
            full("s" + i, "SSH", i);
        }
        for (int i = 0; i < 4; i++) {
            full("t" + i, "TP", i);
        }
        assertThat(drafts(HOUR)).containsExactly("0.0-1.0 s0,t0", "1.0-2.0 s1,t1", "2.0-3.0 t2", "3.0-4.0 s3,t3");
    }

    // [utest->dsn~archive-sets~1]
    @Test
    void anImportCanHaveOneTimeOrAWeek() {
        full("s", "SSH", 5);
        assertThat(drafts(Duration.ofMinutes(15))).containsExactly("5.0-5.25 s");
        own.clear();
        for (int i = 0; i < 168; i++) {
            full("w" + i, "SSH", i);
        }
        assertThat(drafts(HOUR)).hasSize(168).endsWith("167.0-168.0 w167");
        // A set is never longer than the setting of the archive, also if the times have a large distance.
        own.clear();
        full("a", "SSH", 0);
        full("b", "SSH", 24);
        assertThat(drafts(HOUR)).containsExactly("0.0-1.0 a", "24.0-25.0 b");
    }

    // [utest->dsn~archive-sets~1]
    @Test
    void theHeaderCanTellTheEnd() {
        add(true, "a", false, "SSH", at(0), at(2), 0, false, List.of());
        add(true, "b", false, "SSH", at(3), at(4), 0, false, List.of());
        add(true, "t", false, "TP", null, null, 0, false, List.of());
        assertThat(drafts(HOUR)).containsExactly("0.0-2.0 a,t", "3.0-4.0 b,t");
    }

    // [utest->dsn~archive-sets~1]
    @Test
    void theNewestFileOfAnImportApplies() {
        add(true, "new", false, "SSH", at(0), null, 9, false, List.of());
        add(true, "old", false, "SSH", at(0), null, 5, false, List.of());
        assertThat(drafts(HOUR)).containsExactly("0.0-1.0 new");
        assertThat(rules().drafts(own, HOUR).getFirst().created()).isEqualTo(DAY.minusSeconds(3591));
    }

    // [utest->dsn~archive-sets~1]
    @Test
    void aFileWithoutValuesBelongsToNoSet() {
        add(true, "x", false, null, at(0), null, 0, false, List.of());
        add(true, "d", true, null, null, null, 0, false, List.of(), "unknown");
        assertThat(rules().drafts(own, HOUR)).isEmpty();
    }

    // [utest->dsn~archive-sets~1]
    @Test
    void followsDependenciesOfEarlierImports() {
        earlier("bd", "EQBD");
        earlier("e", "EQ", "bd");
        var ssh = full("s", "SSH", 0, "e");
        var tp = full("t", "TP", 0, "e", "s");
        var result = examine(ssh, tp);
        assertThat(result.status()).isEqualTo(Status.COMPLETE);
        assertThat(result.members()).containsExactlyInAnyOrder(1L, 2L, 3L, 4L);
        assertThat(result.profiles()).containsExactly("EQ", "EQBD", "SSH", "TP");
    }

    // [utest->dsn~archive-sets~1]
    @Test
    void namesTheMissingData() {
        var ssh = full("s", "SSH", 0, "e");
        assertThat(examine(ssh)).isEqualTo(new Result(Status.INCOMPLETE, null, List.of("e"), List.of("EQ", "TP"), List.of("SSH"), List.of(1L)));
    }

    // [utest->dsn~archive-sets~1]
    @Test
    void followsAChainOfDifferences() {
        earlier("e", "EQ");
        add(false, "s0", false, "SSH", at(0), null, 0, false, List.of("e"));
        add(false, "s1", true, null, at(1), null, 0, false, List.of(), "s0");
        var s2 = add(true, "s2", true, null, at(2), null, 0, false, List.of(), "s1");
        var tp = full("t", "TP", 2, "e", "s2");
        assertThat(drafts(HOUR)).containsExactly("2.0-3.0 s2,t");
        var result = examine(s2, tp);
        assertThat(result.status()).isEqualTo(Status.COMPLETE);
        assertThat(result.members()).hasSize(5);
        known.remove("s0");
        assertThat(examine(s2, tp).missingModels()).containsExactly("s0");
    }

    // [utest->dsn~archive-sets~1]
    @Test
    void aBaseCanAlsoBeADependency() {
        earlier("e", "EQ");
        add(false, "s0", false, "SSH", at(0), null, 0, false, List.of("e"));
        var s1 = add(true, "s1", true, "SSH", at(0), null, 0, false, List.of("s0", "e"), "s0");
        assertThat(examine(s1, full("t", "TP", 0, "e")).status()).isEqualTo(Status.COMPLETE);
    }

    // [utest->dsn~archive-sets~1]
    @Test
    void findsConflicts() {
        earlier("e1", "EQ");
        earlier("e2", "EQ");
        var one = full("s", "SSH", 0, "e1");
        var other = full("t", "TP", 0, "e2");
        assertThat(examine(one, other).status()).isEqualTo(Status.CONFLICT);
        assertThat(examine(one, other).reason()).contains("two versions", "e1", "e2");
        var without = add(true, "d", true, "TP", at(0), null, 0, false, List.of("e1"));
        assertThat(examine(one, without).reason()).contains("exactly one model");
        add(false, "x", true, "TP", at(0), null, 0, false, List.of(), "y");
        var circle = add(true, "y", true, "TP", at(0), null, 0, false, List.of("e1"), "x");
        assertThat(examine(one, circle).reason()).contains("change each other");
        var twice = add(true, "z", false, "TP", at(0), null, 0, true, List.of("e1"));
        assertThat(examine(one, twice).reason()).contains("different content", "z");
    }

    // [utest->dsn~archive-sets~1]
    @Test
    void separatesAuthorities() {
        full("s", "SSH", 0);
        own.add(new DeliveredModel(99, "o", false, "south", "SSH", List.of("SSH"), at(0), null, DAY, false, List.of(), List.of()));
        assertThat(rules().drafts(own, HOUR)).extracting(Draft::authority).containsExactly(NORTH, "south");
    }

    private static Item item(long id, double start, double end, String status, int created) {
        return new Item(id, at(start), at(end), status, DAY.plusSeconds(created), DAY);
    }

    private static String states(Item... items) {
        return Overviews.row(NORTH, List.of(items), DAY, HOUR, 4).states();
    }

    // [utest->dsn~archive-overview~1]
    @Test
    void showsTheStates() {
        assertThat(states()).isEqualTo("----");
        assertThat(states(item(1, 0.5, 1.5, "COMPLETE", 1), item(2, 1.5, 2.5, "INCOMPLETE", 1), item(3, 2.5, 3.5, "CONFLICT", 1))).isEqualTo("CIX-");
        // The newest set is not usable, thus the older one applies.
        assertThat(states(item(1, 0, 4, "COMPLETE", 1), item(2, 1, 2, "INCOMPLETE", 2), item(3, 2, 3, "COMPLETE", 2))).isEqualTo("COCC");
        // Two quarters of the hour are missing.
        assertThat(states(item(1, 0, 0.25, "COMPLETE", 1), item(2, 0.75, 1, "COMPLETE", 1))).isEqualTo("P---");
        assertThat(states(item(1, 0, 0.5, "COMPLETE", 1), item(2, 0.5, 1, "CONFLICT", 1))).isEqualTo("X---");
    }

    // [utest->dsn~archive-newest~1]
    @Test
    void theNewestCompleteSetApplies() {
        var row = Overviews.row(NORTH, List.of(item(1, 0, 1, "COMPLETE", 5), item(2, 0, 1, "COMPLETE", 7), item(3, 0, 1, "INCOMPLETE", 9), item(4, -1, 1, "COMPLETE", 2)), DAY, HOUR, 2);
        assertThat(row.sets()).containsExactly(2L, null);
        assertThat(row.versions()).containsExactly(4, 0);
        assertThat(row.states()).isEqualTo("O-");
        // The arrival decides only between equal creation times.
        var late = new Item(1, at(0), at(1), "COMPLETE", DAY, at(5));
        var early = new Item(2, at(0), at(1), "COMPLETE", DAY, at(4));
        assertThat(Overviews.choice(List.of(late, early), at(0)).usable()).isSameAs(late);
    }
}
