package io.github.arnebdt.cimnemom.nmm.delivery;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.arnebdt.cimnemom.nmm.delivery.Overviews.Item;
import io.github.arnebdt.cimnemom.nmm.delivery.SetRules.Draft;
import io.github.arnebdt.cimnemom.nmm.delivery.SetRules.Result;
import io.github.arnebdt.cimnemom.nmm.delivery.SetRules.Status;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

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

    private static DeliveredModel model(long number, String id, boolean isDifference, String authority, String profile, Instant start, Instant end, int created, String version,
                                        boolean isConflict, List<String> needs, String... bases) {
        return new DeliveredModel(number, id, isDifference, authority, profile == null ? List.of() : List.of(profile.split(" ")), start, end, DAY.minusSeconds(3600).plusSeconds(created),
                version, isConflict, true, needs, List.of(bases));
    }

    /** A file that nobody can use. Null means that its header does not tell the value. */
    private void broken(String id, String authority, String profile, Double start, int created) {
        own.add(model(++number, id, false, authority, profile, start == null ? null : at(start), null, created, null, false, List.of()).unreadable());
    }

    private DeliveredModel add(boolean isOwn, String id, boolean isDifference, String profile, Instant start, Instant end, int created, boolean isConflict, List<String> needs, String... bases) {
        var model = model(++number, id, isDifference, profile == null ? null : NORTH, profile, start, end, created, null, isConflict, needs, bases);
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
        return new SetRules(List.of("EQ", "EQBD", "TPBD"), known, 5);
    }

    private List<String> drafts(Duration longest) {
        return drafts(longest, false);
    }

    /** The text of a set contains its period, its models, and the profiles with a model of a different time. */
    private List<String> drafts(Duration longest, boolean isDamaged) {
        return all(longest, isDamaged).stream().map(draft -> hours(draft.start()) + "-" + hours(draft.end()) + " "
                + String.join(",", draft.chosen().stream().map(DeliveredModel::identifier).toList())
                + draft.otherTimes().stream().map(time -> " " + time.profile() + "@" + (time.start() == null ? "?" : hours(time.start()))).collect(Collectors.joining())).toList();
    }

    private List<Draft> all(Duration longest, boolean isDamaged) {
        return rules().authorities(own, isDamaged).stream().flatMap(authority -> SetRules.drafts(authority, longest, Duration.ofHours(25)).stream()).toList();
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
        assertThat(drafts(HOUR)).containsExactly("0.0-0.25 s0,t", "0.25-0.5 s1,t TP@0.0", "0.5-0.75 s2,t TP@0.0", "0.75-1.0 s3,t TP@0.0");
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
        assertThat(drafts(HOUR.multipliedBy(2))).containsExactly("0.0-2.0 a,t TP@?", "3.0-4.0 b,t TP@?");
        // A set is never longer than the setting of the archive.
        assertThat(drafts(HOUR)).containsExactly("0.0-1.0 a,t TP@?", "3.0-4.0 b,t TP@?");
    }

    // [utest->dsn~archive-sets~1]
    @Test
    void anEndThatIsFarAwayHidesNoMissingTime() {
        var year = at(24 * 365);
        for (int i : List.of(0, 1, 2, 4)) {
            add(true, "s" + i, false, "SSH", at(i), year, 0, false, List.of());
        }
        for (int i : List.of(0, 1, 2, 3, 4)) {
            add(true, "t" + i, false, "TP", at(i), year, 0, false, List.of());
        }
        for (boolean isDamaged : List.of(false, true)) {
            assertThat(drafts(HOUR, isDamaged)).containsExactly("0.0-1.0 s0,t0", "1.0-2.0 s1,t1", "2.0-3.0 s2,t2", "3.0-4.0 t3", "4.0-5.0 s4,t4");
        }
        own.removeIf(model -> model.identifier().equals("t3"));
        assertThat(drafts(HOUR)).containsExactly("0.0-1.0 s0,t0", "1.0-2.0 s1,t1", "2.0-3.0 s2,t2", "4.0-5.0 s4,t4");
        // The ends of the SSH are not correct. Thus nobody can believe the end of the only TP.
        own.removeIf(model -> model.profile().equals("TP"));
        add(true, "t", false, "TP", at(0), at(8), 0, false, List.of());
        assertThat(drafts(HOUR)).containsExactly("0.0-1.0 s0,t", "1.0-2.0 s1,t TP@0.0", "2.0-3.0 s2,t TP@0.0", "4.0-5.0 s4,t TP@0.0");
        // One file for each profile: no other file shows that the end is not correct, but it is too far away.
        own.clear();
        add(true, "s", false, "SSH", at(0), year, 0, false, List.of());
        add(true, "x", false, "TP", at(1), year, 0, false, List.of());
        assertThat(drafts(HOUR)).containsExactly("0.0-1.0 s", "1.0-2.0 s,x SSH@0.0");
        assertThat(drafts(HOUR, true)).containsExactly("0.0-1.0 s", "1.0-2.0 x");
    }

    // [utest->dsn~archive-sets~1]
    @Test
    void aSetIsNotLongerThanItsFiles() {
        for (double time : List.of(0.0, 0.25, 0.5, 1.0)) {
            full("t" + time, "TP", time);
        }
        add(true, "s0", false, "SSH", at(0), at(1), 0, false, List.of());
        add(true, "s1", false, "SSH", at(1), at(2), 0, false, List.of());
        // The TP for 00:45 is absent. The end of the SSH does not tell that the TP of 00:30 applies.
        assertThat(drafts(HOUR)).containsExactly("0.0-0.25 t0.0,s0", "0.25-0.5 t0.25,s0", "0.5-0.75 t0.5,s0", "1.0-1.25 t1.0,s1");
    }

    // [utest->dsn~archive-sets~1]
    @Test
    void theLengthIsUncertainIfAnUnknownFileIsPossible() {
        full("s0", "SSH", 0);
        full("s2", "SSH", 0.5);
        assertThat(all(HOUR, false)).noneMatch(Draft::isUncertain);
        assertThat(all(HOUR, true)).hasSize(2).allMatch(Draft::isUncertain);
        broken("x", NORTH, "SSH", null, 0);
        assertThat(all(HOUR, false)).allMatch(Draft::isUncertain);
        // The header tells the end.
        own.clear();
        add(true, "s", false, "SSH", at(0), at(1), 0, false, List.of());
        assertThat(all(HOUR, true)).noneMatch(Draft::isUncertain);
        // Possibly the next TP is one of the unknown files. The end of the SSH tells nothing about it.
        full("t", "TP", 0);
        assertThat(all(HOUR, true)).allMatch(Draft::isUncertain);
        assertThat(all(HOUR, false)).noneMatch(Draft::isUncertain);
    }

    // [utest->dsn~archive-sets~1]
    @Test
    void aModelWithoutAStartStopsAtItsEnd() {
        full("s0", "SSH", 0);
        full("s1", "SSH", 1);
        full("s2", "SSH", 2);
        add(true, "t", false, "TP", null, at(1.5), 0, false, List.of());
        assertThat(drafts(HOUR)).containsExactly("0.0-1.0 s0,t TP@?", "1.0-1.5 s1,t TP@?", "2.0-3.0 s2");
        // An older file can apply for a longer time.
        add(true, "u", false, "TP", null, null, -5, false, List.of());
        assertThat(drafts(HOUR)).endsWith("2.0-3.0 s2,u TP@?");
    }

    // [utest->dsn~archive-sets~1]
    @Test
    void anUnreadableDifferenceTakesNoValuesFromItsBase() {
        add(false, "b", false, "TP", at(0), null, 0, false, List.of());
        full("s0", "SSH", 0);
        full("s1", "SSH", 1);
        full("t0", "TP", 0);
        // The end of this file is missing, and with it possibly its time.
        own.add(model(++number, "d", true, null, null, null, null, 9, null, false, List.of(), "b").unreadable());
        assertThat(drafts(HOUR)).containsExactly("0.0-1.0 s0,t0", "1.0-2.0 s1");
        assertThat(all(HOUR, false)).allMatch(Draft::isUncertain);
        assertThat(rules().waitsFor(own.getLast())).isEmpty();
    }

    // [utest->dsn~archive-sets~1]
    @Test
    void theNewestFileOfAnImportApplies() {
        add(true, "new", false, "SSH", at(0), null, 9, false, List.of());
        add(true, "old", false, "SSH", at(0), null, 5, false, List.of());
        assertThat(drafts(HOUR)).containsExactly("0.0-1.0 new");
        assertThat(all(HOUR, false).getFirst().created()).isEqualTo(DAY.minusSeconds(3591));
    }

    // [utest->dsn~archive-sets~1]
    @Test
    void aFileWithoutValuesBelongsToNoSet() {
        add(true, "x", false, null, at(0), null, 0, false, List.of());
        add(true, "d", true, null, null, null, 0, false, List.of(), "unknown");
        assertThat(all(HOUR, false)).isEmpty();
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
        assertThat(examine(ssh)).isEqualTo(new Result(Status.INCOMPLETE, null, List.of("e"), List.of("EQ", "TP"), List.of("SSH"), List.of(1L), List.of()));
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
        own.add(model(99, "o", false, "south", "SSH", at(0), null, 0, null, false, List.of()));
        assertThat(all(HOUR, false)).extracting(Draft::authority).containsExactly(NORTH, "south");
    }

    // [utest->dsn~archive-sets~1]
    @Test
    void marksAModelOfADifferentTime() {
        for (int i = 0; i < 4; i++) {
            full("s" + i, "SSH", i);
        }
        full("t0", "TP", 0);
        full("t2", "TP", 2);
        assertThat(drafts(HOUR)).containsExactly("0.0-1.0 s0,t0", "1.0-2.0 s1,t0 TP@0.0", "2.0-3.0 s2,t2", "3.0-4.0 s3,t2 TP@2.0");
        // Nobody knows if the archive in the archive contained the TP.
        assertThat(drafts(HOUR, true)).containsExactly("0.0-1.0 s0,t0", "1.0-2.0 s1", "2.0-3.0 s2,t2", "3.0-4.0 s3");
        // A header that tells the end needs no mark.
        own.removeLast();
        add(true, "t9", false, "TP", at(2), at(4), 0, false, List.of());
        assertThat(drafts(HOUR, true)).endsWith("3.0-4.0 s3,t9");
        assertThat(drafts(HOUR)).endsWith("3.0-4.0 s3,t9");
    }

    // [utest->dsn~archive-sets~1]
    @Test
    void anUnreadableFileKeepsItsPlace() {
        for (int i = 0; i < 3; i++) {
            full("s" + i, "SSH", i, "e");
        }
        earlier("e", "EQ");
        var tp = full("t0", "TP", 0, "e");
        broken("x", NORTH, "TP", 1.0, 5);
        assertThat(drafts(HOUR)).containsExactly("0.0-1.0 s0,t0", "1.0-2.0 s1,x", "2.0-3.0 s2");
        var second = all(HOUR, false).get(1);
        assertThat(second.created()).isEqualTo(DAY.minusSeconds(3595));
        var result = examine(second.chosen().toArray(DeliveredModel[]::new));
        assertThat(result.status()).isEqualTo(Status.INCOMPLETE);
        assertThat(result.missingProfiles()).containsExactly("TP");
        assertThat(result.reason()).contains("nobody can use (TP)");
        // Also a file that the archive does not need makes the set unusable.
        assertThat(rules().examine(second.chosen(), List.of("EQ", "SSH")).status()).isEqualTo(Status.INCOMPLETE);
        // The correct file came later, with the same identifier or with the same time.
        full("x", "TP", 1, "e");
        assertThat(drafts(HOUR).get(1)).isEqualTo("1.0-2.0 s1,x");
        assertThat(examine(all(HOUR, false).get(1).chosen().toArray(DeliveredModel[]::new)).status()).isEqualTo(Status.COMPLETE);
        own.removeLast();
        add(true, "y", false, "TP", at(1), null, 5, false, List.of("e"));
        assertThat(drafts(HOUR).get(1)).isEqualTo("1.0-2.0 s1,y");
        assertThat(tp.isReadable()).isTrue();
    }

    // [utest->dsn~archive-sets~1]
    @Test
    void aFileWithUnknownDataStopsAssumptions() {
        full("s0", "SSH", 0);
        full("s1", "SSH", 1);
        full("t0", "TP", 0);
        var all = List.copyOf(own);
        assertThat(drafts(HOUR)).endsWith("1.0-2.0 s1,t0 TP@0.0");
        for (var item : List.of(new String[]{null, null}, new String[]{NORTH, null}, new String[]{NORTH, "TP"}, new String[]{null, "TP"})) {
            broken("x", item[0], item[1], null, 0);
            assertThat(drafts(HOUR)).as(String.join(" ", List.of(String.valueOf(item[0]), String.valueOf(item[1])))).endsWith("1.0-2.0 s1");
            own.clear();
            own.addAll(all);
        }
        // This file is certainly for a different authority, or for a different profile.
        broken("x", "south", "TP", null, 0);
        broken("x", NORTH, "SV", null, 0);
        broken("x", NORTH, "EQ", null, 0);
        assertThat(drafts(HOUR)).endsWith("1.0-2.0 s1,t0 TP@0.0");
    }

    // [utest->dsn~archive-sets~1]
    @Test
    void aFileWithSeveralProfilesAppliesForAllOfThem() {
        full("b0", "SSH TP", 0);
        full("s1", "SSH", 1);
        assertThat(drafts(HOUR)).containsExactly("0.0-1.0 b0", "1.0-2.0 b0,s1 TP@0.0");
        var mixed = full("m", "EQ SSH", 1);
        assertThat(rules().isMixed(mixed)).isTrue();
        assertThat(rules().isMixed(earlier("e", "EQ EQBD"))).isFalse();
        assertThat(drafts(HOUR)).hasSize(2);
    }

    // [utest->dsn~archive-sets~1]
    @Test
    void theVersionDecidesBetweenEqualCreationTimes() {
        own.add(model(1, "a", false, NORTH, "SSH", at(0), null, 0, "10", false, List.of()));
        own.add(model(2, "b", false, NORTH, "SSH", at(0), null, 0, "9", false, List.of()));
        assertThat(drafts(HOUR)).containsExactly("0.0-1.0 a");
        // The replacement in the header is more certain than the version.
        own.add(model(3, "c", false, NORTH, "SSH", at(0), null, 0, "1", false, List.of(), "a"));
        assertThat(drafts(HOUR)).containsExactly("0.0-1.0 c");
    }

    // [utest->dsn~archive-sets~1]
    @Test
    void aBaseInTheDependenciesDoesNotHideOtherDependencies() {
        earlier("e1", "EQ");
        earlier("e2", "EQ");
        add(false, "s0", false, "SSH", at(0), null, 0, false, List.of("e1"));
        add(false, "s1", true, "SSH", at(1), null, 0, false, List.of("s0"), "s0");
        var s2 = add(true, "s2", true, "SSH", at(2), null, 0, false, List.of("s1", "s0"), "s1");
        var result = examine(s2, full("t", "TP", 2, "e2"));
        assertThat(result.reason()).contains("two versions", "e1", "e2");
        // A TP without a dependency: the equipment comes from the first model of the chain.
        assertThat(examine(s2, full("u", "TP", 2)).status()).isEqualTo(Status.COMPLETE);
    }

    private List<Result> results() {
        return all(HOUR, false).stream().map(draft -> examine(draft.chosen().toArray(DeliveredModel[]::new))).toList();
    }

    // [utest->dsn~archive-sets~1]
    @Test
    void aTopologyBelongsToTheHypothesisThatItNames() {
        earlier("e", "EQ");
        full("s0", "SSH", 0, "e");
        full("t0", "TP", 0, "s0");
        full("s1", "SSH", 1, "e");
        assertThat(drafts(HOUR)).containsExactly("0.0-1.0 s0,t0", "1.0-2.0 t0,s1 TP@0.0");
        assertThat(results()).extracting(Result::status).containsExactly(Status.COMPLETE, Status.INCOMPLETE);
        assertThat(results().getLast().reason()).isEqualTo("The TP t0 names the SSH s0 for 2026-01-01T00:00:00Z. It does not belong to the SSH s1 for 2026-01-01T01:00:00Z.");
        assertThat(results().getLast().missingProfiles()).isEmpty();
        // The other direction: the TP of the second hour names the SSH of the first hour. Then this is no assumption.
        own.removeLast();
        full("t1", "TP", 1, "s0", "e");
        assertThat(drafts(HOUR)).containsExactly("0.0-1.0 s0,t0", "1.0-2.0 s0,t1");
        assertThat(results()).extracting(Result::status).containsOnly(Status.COMPLETE);
        // The import also has an SSH for this hour, thus the two files do not belong together.
        full("s1", "SSH", 1, "e");
        assertThat(results().getLast().status()).isEqualTo(Status.INCOMPLETE);
        // The TP also names the correct one.
        own.removeIf(model -> model.identifier().equals("t1"));
        full("t2", "TP", 1, "s0", "s1");
        assertThat(results().getLast().status()).isEqualTo(Status.COMPLETE);
        // A missing SSH stays missing.
        own.removeLast();
        full("t3", "TP", 1, "s9");
        assertThat(results().getLast().missingModels()).containsExactly("s9");
    }

    // [utest->dsn~archive-sets~1]
    @Test
    void aTopologyCanNameTheVersionBeforeACorrection() {
        earlier("e", "EQ");
        full("s", "SSH", 0, "e");
        add(true, "v", false, "SSH", at(0), null, 5, false, List.of("e"), "s");
        full("t", "TP", 0, "s");
        assertThat(drafts(HOUR)).containsExactly("0.0-1.0 v,t");
        assertThat(results().getFirst()).satisfies(result -> {
            assertThat(result.status()).isEqualTo(Status.COMPLETE);
            assertThat(result.oldVersions()).containsExactly("s");
        });
        // A correction of the correction.
        add(true, "w", false, "SSH", at(0), null, 9, false, List.of("e"), "v");
        assertThat(results().getFirst().oldVersions()).containsExactly("s");
        // The new TP needs no mark.
        add(true, "u", false, "TP", at(0), null, 9, false, List.of("w"));
        assertThat(results().getFirst().oldVersions()).isEmpty();
        // Without the replacement in its header, nobody knows which one is correct.
        own.clear();
        full("x", "SSH", 0, "e");
        full("y", "TP", 0, "s");
        assertThat(results().getFirst().status()).isEqualTo(Status.CONFLICT);
        assertThat(results().getFirst().reason()).contains("two versions of the same data (SSH)");
    }

    // [utest->dsn~archive-sets~1]
    @Test
    void aDifferenceBelongsOnlyToTheModelsThatItNamesItself() {
        earlier("e", "EQ");
        full("s0", "SSH", 0, "e");
        full("t0", "TP", 0, "s0");
        add(true, "s1", true, "SSH", at(1), null, 0, false, List.of(), "s0");
        // This header names no SSH. The one of its base is for the time of the base.
        add(true, "t1", true, "TP", at(1), null, 0, false, List.of(), "t0");
        assertThat(results()).extracting(Result::status).containsOnly(Status.COMPLETE);
        own.removeLast();
        add(true, "u1", true, "TP", at(1), null, 0, false, List.of("s1"), "t0");
        assertThat(results()).extracting(Result::status).containsOnly(Status.COMPLETE);
        own.removeLast();
        add(true, "w1", true, "TP", at(1), null, 0, false, List.of("s0"), "t0");
        assertThat(results().getLast().status()).isEqualTo(Status.INCOMPLETE);
        // A correction for the time of the base takes also this value from the base.
        own.removeLast();
        add(true, "c", true, null, null, null, 5, false, List.of(), "t0");
        assertThat(drafts(HOUR).getLast()).isEqualTo("1.0-2.0 s1,c TP@0.0");
        assertThat(results().getLast().reason()).contains("The TP c names the SSH s0");
    }

    // [utest->dsn~archive-sets~1]
    // [utest->dsn~archive-limits~1]
    @Test
    void anIncorrectHeaderStopsNoOtherSet() {
        full("s0", "SSH", 0);
        add(true, "p", false, "TP", at(0), at(0), 0, false, List.of());
        // The start comes from the base. Thus the reader of the header cannot find this error.
        add(false, "b", false, "TP", at(2), null, 0, false, List.of());
        add(true, "d", true, null, null, at(1), 0, false, List.of(), "b");
        assertThat(drafts(HOUR)).containsExactly("0.0-1.0 s0,p", "2.0-3.0 s0,d SSH@0.0");
        assertThat(examine(all(HOUR, false).getLast().chosen().getLast()).reason()).contains("nobody can use");
        for (int i = 1; i < 9; i++) {
            add(false, "c" + i, true, "SSH", at(0), null, 0, false, List.of(), "c" + (i - 1));
        }
        assertThat(examine(known.get("c8")).reason()).contains("more than 5 models", "max-chain");
        assertThat(examine(known.get("c3")).missingModels()).containsExactly("c0");
        assertThat(rules().waitsFor(add(true, "w", true, null, null, null, 0, false, List.of(), "unknown"))).contains("unknown");
        assertThat(rules().waitsFor(known.get("c3"))).isEmpty();
    }

    private static Item item(long id, double start, double end, String status, int created) {
        return new Item(id, at(start), at(end), at(end), status, DAY.plusSeconds(created), DAY, DAY, false, false, false, false);
    }

    private static String states(Item... items) {
        return Overviews.row(NORTH, List.of(items), DAY, HOUR, 4).row().states();
    }

    // [utest->dsn~archive-overview~1]
    @Test
    void showsTheStates() {
        assertThat(states()).isEqualTo("----");
        assertThat(states(item(1, 0.5, 1.5, "COMPLETE", 1), item(2, 1.5, 2.5, "INCOMPLETE", 1), item(3, 2.5, 3.5, "CONFLICT", 1))).isEqualTo("CIXX");
        // A set from before can end in a step without a new set.
        assertThat(states(item(1, 0.5, 1.5, "COMPLETE", 1))).isEqualTo("CP--");
        // The newest set is not usable, thus the older one applies.
        assertThat(states(item(1, 0, 4, "COMPLETE", 1), item(2, 1, 2, "INCOMPLETE", 2), item(3, 2, 3, "COMPLETE", 2))).isEqualTo("COCC");
        // Two quarters of the hour are missing.
        assertThat(states(item(1, 0, 0.25, "COMPLETE", 1), item(2, 0.75, 1, "COMPLETE", 1))).isEqualTo("P---");
        // The first quarter is missing. But a set for one hour in the middle of the hour is the usual one.
        assertThat(states(item(1, 0.25, 0.5, "COMPLETE", 1), item(2, 0.5, 1, "COMPLETE", 1))).isEqualTo("P---");
        assertThat(states(item(1, -1, 0.25, "CONFLICT", 1), item(2, 0.25, 0.5, "COMPLETE", 1), item(3, 0.5, 1, "COMPLETE", 1))).isEqualTo("X---");
        assertThat(states(item(1, 0.75, 1.75, "COMPLETE", 1))).isEqualTo("CP--");
        assertThat(states(item(1, 0, 0.5, "COMPLETE", 1), item(2, 0.5, 1, "CONFLICT", 1))).isEqualTo("X---");
    }

    /** Sets of different imports for one hour each. The usual distance comes from their starts. */
    private static Overviews.Result quarters(Duration step, int times, double... starts) {
        var distances = new Distances(Arrays.stream(starts).mapToObj(SetRulesTest::at).toList(), Duration.ofDays(1));
        var items = new ArrayList<Item>();
        for (double start : starts) {
            var item = item(items.size() + 1, start, start + 1, "COMPLETE", items.size());
            items.add(item.with(distances.usualEnd(item.start(), item.end()), false));
        }
        return Overviews.row(NORTH, items, DAY, step, times);
    }

    // [utest->dsn~archive-overview~1]
    // [utest->dsn~archive-marks~1]
    @Test
    void marksASetThatIsLongerThanUsual() {
        var quarter = Duration.ofMinutes(15);
        assertThat(quarters(quarter, 4, 0, 0.25, 0.75).row().marks()).isEqualTo("..L.");
        assertThat(quarters(HOUR, 1, 0, 0.25, 0.75).row().marks()).isEqualTo("L");
        assertThat(quarters(HOUR, 1, 0, 0.25, 0.5, 0.75).row().marks()).isEqualTo(".");
        // Two quarters do not make a complete hour.
        assertThat(quarters(HOUR, 1, 0.5, 0.75).row().states()).isEqualTo("P");
        // The usual case has no mark, also in the middle of the hour.
        assertThat(quarters(HOUR, 3, 0.5, 1.5, 2.5).row()).satisfies(row -> assertThat(row.states() + row.marks()).isEqualTo("CCC..."));
        // One time tells nothing. Times that are far away also tell nothing.
        assertThat(quarters(HOUR, 2, 0, 100, 100.25).row().marks()).isEqualTo("..");
        // The next day is near.
        assertThat(quarters(HOUR, 1, 0, 24, 24.25).row().marks()).isEqualTo("L");
        assertThat(quarters(HOUR, 1, 0, -0.25).row().marks()).isEqualTo("L");
        // On the next day, the authority sends quarter hours. This day has its own distance.
        assertThat(quarters(HOUR, 3, 0, 1, 2, 24, 24.25).row().marks()).isEqualTo("...");
    }

    // [utest->dsn~archive-overview~1]
    // [utest->dsn~archive-marks~1]
    @Test
    void showsTheMostImportantMark() {
        var item = item(1, 0, 1, "COMPLETE", 1);
        var end = item.end();
        Function<Item, String> mark = one -> Overviews.row(NORTH, List.of(one), DAY, HOUR, 1).row().marks();
        assertThat(mark.apply(item)).isEqualTo(".");
        assertThat(item.assumedFrom()).isNull();
        var uncertain = new Item(1, at(0), end, end, "COMPLETE", DAY, DAY, DAY, false, false, true, false);
        assertThat(mark.apply(uncertain)).isEqualTo("L");
        assertThat(uncertain.assumedFrom()).isEqualTo(at(0));
        // The complete set is uncertain, not only the time after its usual end.
        assertThat(uncertain.with(at(0.5), false).assumedFrom()).isEqualTo(at(0));
        assertThat(item.with(at(0.5), false).assumedFrom()).isEqualTo(at(0.5));
        assertThat(mark.apply(new Item(1, at(0), end, end, "COMPLETE", DAY, DAY, DAY, true, true, true, false))).isEqualTo("T");
        assertThat(mark.apply(new Item(1, at(0), end, end, "COMPLETE", DAY, DAY, DAY, false, true, true, false))).isEqualTo("S");
        assertThat(mark.apply(new Item(1, at(0), end, end, "COMPLETE", DAY, DAY, DAY, true, false, true, true))).isEqualTo("V");
    }

    // [utest->dsn~archive-newest~1]
    @Test
    void theNewestCompleteSetApplies() {
        var row = Overviews.row(NORTH, List.of(item(1, 0, 1, "COMPLETE", 5), item(2, 0, 1, "COMPLETE", 7), item(3, 0, 1, "INCOMPLETE", 9), item(4, -1, 1, "COMPLETE", 2)), DAY, HOUR, 2).row();
        assertThat(row.sets()).containsExactly(2L, null);
        assertThat(row.versions()).containsExactly(4, 0);
        assertThat(row.states()).isEqualTo("O-");
        // The arrival decides only between equal creation times.
        var late = new Item(1, at(0), at(1), at(1), "COMPLETE", DAY, at(5), at(5), false, false, false, false);
        var early = new Item(2, at(0), at(1), at(1), "COMPLETE", DAY, at(4), at(4), false, false, false, false);
        assertThat(Overviews.choice(List.of(late, early), at(0)).usable()).isSameAs(late);
        // The same applies to a set that is not usable: nobody must believe that the complete one is the newest.
        var unusable = new Item(3, at(0), at(1), at(1), "INCOMPLETE", DAY, at(6), null, false, false, false, false);
        assertThat(Overviews.choice(List.of(late, unusable), at(0)).isOlder()).isTrue();
        assertThat(Overviews.choice(List.of(late, new Item(4, at(0), at(1), at(1), "INCOMPLETE", DAY, at(3), null, false, false, false, false)), at(0)).isOlder()).isFalse();
    }
}
