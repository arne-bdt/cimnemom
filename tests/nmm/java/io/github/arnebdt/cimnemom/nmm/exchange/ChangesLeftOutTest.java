package io.github.arnebdt.cimnemom.nmm.exchange;

import de.soptim.opencgmes.cimxml.graph.CimHeaderForm;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.TimeSlots;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.vocabulary.RDF;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Each profile has its own times. Thus the same change can be important for one profile, and usual for a different one. */
// [utest->dsn~changes-left-out~1]
class ChangesLeftOutTest {

    private static final Part BASE = new Part(Part.Kind.GRID, "SSH", "north", "").at(Instant.parse("2026-01-01T08:00:00Z"));

    private static WorkingData data(String time, boolean isChanged) {
        return data(Instant.parse("2026-01-01T" + time + ":00Z"), isChanged);
    }

    private static WorkingData data(Instant start, boolean isChanged) {
        var info = GraphMemFactory.createDefaultGraph();
        var model = NodeFactory.createURI("urn:x");
        if (!isChanged) {
            info.add(model, RDF.type.asNode(), NodeFactory.createURI("urn:x:FullModel"));
        }
        var link = new WorkingData.Link(new Part(Part.Kind.GRID, "EQ", "north", "").model(), null);
        return new WorkingData(BASE.at(start), info, CimHeaderForm.FULL_MODEL, "north", start, null, null, List.of(link), List.of(), List.of(), model.getURI(), "1");
    }

    private static TimeSlots slots(String resolution) {
        return resolution == null ? TimeSlots.NONE : TimeSlots.of(null, Map.of("SSH", resolution));
    }

    /** The text after a difference model that starts from the data at 08:00. */
    private static String text(String resolution, String time, WorkingData... newest) {
        return text(slots(resolution), time, BASE, false, false, newest);
    }

    private static String full(String resolution, String time, WorkingData... newest) {
        return text(slots(resolution), time, null, false, false, newest);
    }

    private static String text(TimeSlots slots, String time, Part base, boolean isContained, boolean isResult, WorkingData... newest) {
        var changes = new ChangesLeftOut(List.of(newest), slots, data -> isResult);
        var start = Instant.parse("2026-01-01T" + time + ":00Z");
        changes.examine(BASE.at(start), start, base, data -> isContained);
        return changes.text(Set.of(BASE.at(start).model()));
    }

    @Test
    void theTimeResolutionTellsIfAChangeAppliedToTheNewData() {
        var changed = data("08:00", true);
        assertThat(text("global", "09:00", changed)).contains("they applied to this time");
        assertThat(text("daily", "09:00", changed)).contains("they applied to this time");
        assertThat(text("hourly", "08:30", changed)).contains("they applied to this time");
        assertThat(text("hourly", "09:00", changed)).contains("belong to a different time");
        assertThat(text("quarter-hourly", "08:15", changed)).contains("belong to a different time");
        assertThat(text(null, "09:00", changed)).contains("belong to a different time");
        assertThat(text("global", "09:00", data("08:00", false))).isNull();
    }

    @Test
    void findsAlsoAChangeThatIsNotInTheBase() {
        // The sender calculates all differences from the first time.
        assertThat(text("global", "10:00", data("08:00", false), data("09:00", true))).contains("090000Z contained", "they applied to this time");
        assertThat(text("hourly", "10:00", data("08:00", false), data("09:00", true))).isNull();
        // The data at 09:00 already replaced the change at 08:00 for all later times.
        assertThat(text("global", "10:00", data("08:00", true), data("09:00", false))).contains("belong to a different time");
        // A new version of the changed data itself.
        assertThat(text("hourly", "09:00", data("08:00", false), data("09:00", true))).contains("Only the history contains the changes now.").doesNotContain("new data");
    }

    /** One text for a complete week, and not one for each quarter of an hour. */
    @Test
    void aLongPeriodHasAShortText() {
        var changes = new ChangesLeftOut(List.of(data("08:00", true)), TimeSlots.of(null, Map.of("SSH", "quarter-hourly")), data -> false);
        assertThat(changes.isPossible(BASE)).isTrue();
        assertThat(changes.isPossible(new Part(Part.Kind.GRID, "SSH", "south", ""))).isFalse();
        for (int i = 1; i <= 672; i++) {
            var start = Instant.parse("2026-01-01T08:00:00Z").plusSeconds(900L * i);
            changes.examine(BASE.at(start), start, BASE, data -> false);
        }
        assertThat(changes.text(Set.of())).contains("20260101T081500Z and 671 more").hasSizeLessThan(500);
        changes = new ChangesLeftOut(List.of(data("08:00", true)), TimeSlots.NONE, data -> false);
        changes.examine(BASE.at(Instant.parse("2026-01-01T09:00:00Z")), Instant.parse("2026-01-01T09:00:00Z"), BASE, data -> true);
        assertThat(changes.text(Set.of())).isNull();
    }

    /** One text for all changed data, if a person changed a complete week. A header of a response has a maximum length. */
    @Test
    void manyChangesHaveAShortText() {
        var newest = IntStream.range(0, 672).mapToObj(i -> data(Instant.parse("2026-01-01T08:00:00Z").plusSeconds(900L * i), true)).toList();
        var changes = new ChangesLeftOut(newest, TimeSlots.of(null, Map.of("SSH", "quarter-hourly")), data -> false);
        for (var data : newest) {
            changes.examine(data.part(), data.start(), null, other -> false);
        }
        var text = changes.text(newest.stream().map(data -> data.part().model()).collect(Collectors.toSet()));
        assertThat(text).contains("20260101T080000Z and 671 more contained").hasSizeLessThan(500);
        assertThat(ChangesLeftOut.shorten(text)).isEqualTo(text);
        assertThat(ChangesLeftOut.shorten(text + (" " + text).repeat(40))).hasSizeLessThan(4001).endsWith(". The exchange log contains the complete text.");
    }

    @Test
    void aFullModelTellsOnlyAboutItsOwnTime() {
        assertThat(full("global", "09:00", data("08:00", true))).contains("possibly do not contain them", "they applied to this time");
        assertThat(full("hourly", "08:00", data("08:00", true))).contains("If the new models do not contain the changes");
        // The next hour is always new data.
        assertThat(full("hourly", "09:00", data("08:00", true))).isNull();
        // A sender that names the exported change has it.
        assertThat(text(TimeSlots.NONE, "08:00", null, true, false, data("08:00", true))).isNull();
    }

    /** A person did not make the results of a calculation. */
    @Test
    void aResultIsNoChangeOfAPerson() {
        var calculated = data("08:00", true);
        var info = calculated.info();
        calculated = new WorkingData(calculated.part(), info, calculated.form(), "north", calculated.start(), null, null, List.of(), List.of(), List.of(), null, null);
        assertThat(text(TimeSlots.NONE, "08:00", null, false, true, calculated)).isNull();
        assertThat(text(TimeSlots.NONE, "08:00", null, false, false, calculated)).isNotNull();
        // Somebody changed an exchanged result.
        assertThat(text(TimeSlots.NONE, "08:00", null, false, true, data("08:00", true))).isNotNull();
    }
}
