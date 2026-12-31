package io.github.arnebdt.cimnemom.nmm.model;

import de.soptim.opencgmes.cimxml.graph.CimHeaderForm;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.apache.jena.graph.NodeFactory;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// [utest->dsn~time-slots~4]
class TimeSlotsTest {

    private static WorkingData data(String kind, CimHeaderForm form, String start, String end) {
        var part = Part.of(NodeFactory.createURI("cgmes:" + kind + ":SSH:x")).orElseThrow();
        return new WorkingData(part, null, form, "x", start == null ? null : Instant.parse(start), end == null ? null : Instant.parse(end), null,
                List.of(), List.of(), List.of(), null, null);
    }

    private static WorkingData model(String start) {
        return data("model", CimHeaderForm.FULL_MODEL, start, null);
    }

    private static boolean covers(String resolution, String start, String time) {
        return TimeSlots.of(null, Map.of("SSH", resolution)).covers(model(start), Instant.parse(time));
    }

    @Test
    void comparesTheSlotsOfTwoTimes() {
        assertThat(covers("hourly", "2026-01-01T00:30:00Z", "2026-01-01T00:00:00Z")).isTrue();
        assertThat(covers("hourly", "2026-01-01T00:30:00Z", "2026-01-01T00:59:59Z")).isTrue();
        assertThat(covers("hourly", "2026-01-01T00:30:00Z", "2026-01-01T01:00:00Z")).isFalse();
        assertThat(covers("quarter-hourly", "2026-01-01T00:30:00Z", "2026-01-01T00:44:00Z")).isTrue();
        assertThat(covers("quarter-hourly", "2026-01-01T00:30:00Z", "2026-01-01T00:29:00Z")).isFalse();
        assertThat(covers("global", "2026-01-01T00:30:00Z", "2031-01-01T00:00:00Z")).isTrue();
    }

    @Test
    void aDayStartsAtTheTimeOfItsData() {
        // The day in Brussels starts at 23:00 UTC in winter.
        assertThat(covers("daily", "2025-12-31T23:00:00Z", "2025-12-31T22:59:59Z")).isFalse();
        assertThat(covers("daily", "2025-12-31T23:00:00Z", "2025-12-31T23:00:00Z")).isTrue();
        assertThat(covers("daily", "2025-12-31T23:00:00Z", "2026-01-01T22:59:59Z")).isTrue();
        assertThat(covers("daily", "2025-12-31T23:00:00Z", "2026-01-01T23:00:00Z")).isFalse();
        // On this day, the time in Brussels changes. The day has 25 hours.
        var slots = TimeSlots.of("Europe/Brussels", Map.of("SSH", "daily"));
        assertThat(slots.covers(model("2026-10-24T22:00:00Z"), Instant.parse("2026-10-25T22:30:00Z"))).isTrue();
        assertThat(slots.covers(model("2026-10-24T22:00:00Z"), Instant.parse("2026-10-25T23:00:00Z"))).isFalse();
        assertThat(slots.covers(model("2026-03-28T23:00:00Z"), Instant.parse("2026-03-29T22:00:00Z"))).isFalse();
        assertThat(covers("daily", "2026-10-24T22:00:00Z", "2026-10-25T22:30:00Z")).isFalse();
        assertThat(TimeSlots.of(slots.graph())).isEqualTo(slots);
        assertThatThrownBy(() -> TimeSlots.of("Mars", Map.of())).isInstanceOf(VersionException.class).hasMessageContaining("time zone");
        assertThat(Part.parseTime("2026-10-25T02:30:00+02:00")).isEqualTo(Part.parseTime("2026-10-25T00:30Z")).isEqualTo(Part.parseTime("2026-10-25T00:30:00"));
    }

    @Test
    void usesThePeriodOfADataset() {
        var slots = TimeSlots.of(null, Map.of("SSH", "hourly"));
        var time = Instant.parse("2026-01-01T02:00:00Z");
        assertThat(slots.covers(data("model", CimHeaderForm.DATASET, "2026-01-01T00:00:00Z", "2026-01-01T03:00:00Z"), time)).isTrue();
        // The end is not a part of the period. The data that follows starts at this time.
        var period = data("model", CimHeaderForm.DATASET, "2026-01-01T00:00:00Z", "2026-01-01T02:00:00Z");
        assertThat(slots.covers(period, time.minusNanos(1))).isTrue();
        assertThat(slots.covers(period, time)).isFalse();
        assertThat(slots.covers(period, period.start())).isTrue();
        assertThat(slots.covers(period, period.start().minusNanos(1))).isFalse();
        assertThat(slots.covers(data("model", CimHeaderForm.DATASET, "2026-01-01T00:00:00Z", null), time)).isFalse();
        assertThat(TimeSlots.NONE.covers(data("model", CimHeaderForm.DATASET, "2026-01-01T00:00:00Z", null), time)).isTrue();
        assertThat(TimeSlots.NONE.covers(model("2026-01-01T01:00:00Z"), time)).isFalse();
        assertThat(slots.covers(model(null), time)).isTrue();
    }

    private static String applies(TimeSlots slots, WorkingData data) {
        var times = slots.applies(data);
        return times.from() + " " + times.until();
    }

    // [utest->dsn~context-interface~4]
    @Test
    void tellsTheTimesToWhichDataApplies() {
        var start = "2026-01-01T00:30:00Z";
        var end = "2026-01-01T03:00:00Z";
        assertThat(applies(TimeSlots.NONE, model(start))).isEqualTo(start + " " + start);
        assertThat(applies(TimeSlots.NONE, model(null))).isEqualTo("null null");
        assertThat(applies(TimeSlots.of(null, Map.of("SSH", "global")), model(start))).isEqualTo("null null");
        assertThat(applies(TimeSlots.of(null, Map.of("SSH", "hourly")), model(start))).isEqualTo("2026-01-01T00:00:00Z 2026-01-01T01:00:00Z");
        // This day has 25 hours.
        assertThat(applies(TimeSlots.of("Europe/Brussels", Map.of("SSH", "daily")), model("2026-10-24T22:00:00Z"))).isEqualTo("2026-10-24T22:00:00Z 2026-10-25T23:00:00Z");
        var hourly = TimeSlots.of(null, Map.of("SSH", "hourly"));
        assertThat(applies(hourly, data("model", CimHeaderForm.DATASET, start, end))).isEqualTo(start + " " + end);
        assertThat(applies(hourly, data("model", CimHeaderForm.DATASET, start, null))).isEqualTo(start + " 2026-01-01T01:00:00Z");
        assertThat(applies(TimeSlots.NONE, data("model", CimHeaderForm.DATASET, start, null))).isEqualTo(start + " null");
        assertThat(applies(TimeSlots.NONE, data("boundary", CimHeaderForm.FULL_MODEL, start, null))).isEqualTo(start + " null");
    }

    @Test
    void prefersTheLastDataBeforeTheTime() {
        var time = Instant.parse("2026-01-01T02:00:00Z");
        var sorted = Stream.of("2026-01-01T03:00:00Z", "2026-01-01T01:00:00Z", "2026-01-01T04:00:00Z", "2026-01-01T02:00:00Z")
                .map(TimeSlotsTest::model).sorted(TimeSlots.best(time)).map(data -> data.start().toString().substring(11, 13)).toList();
        assertThat(sorted).containsExactly("04", "03", "01", "02");
    }

    @Test
    void rejectsIncorrectSettings() {
        assertThatThrownBy(() -> TimeSlots.of(null, Map.of("SSH", "weekly"))).isInstanceOf(VersionException.class).hasMessageContaining("quarter-hourly");
        var slots = TimeSlots.of(null, Map.of("SSH", "hourly", "EQ", "global"));
        assertThat(TimeSlots.of(slots.graph())).isEqualTo(slots);
    }

    // [utest->dsn~project-complete-models~5]
    @Test
    void theTypeOfAProfileTellsIfItsDataIsStructural() {
        var slots = TimeSlots.of(null, Map.of("SSH", "global"));
        var data = model("2026-01-01T00:30:00Z");
        assertThat(TimeSlots.NONE.isStructure(data)).isTrue();
        assertThat(TimeSlots.NONE.with(ProfileTypes.of(Map.of("SSH", "market-time-unit"))).isStructure(data)).isFalse();
        // Data for all times has no time of its own, for example the topology of a bus-branch grid.
        assertThat(slots.isStructure(data)).isTrue();
        assertThat(slots.with(ProfileTypes.of(Map.of("SSH", "market-time-unit"))).isStructure(data)).isTrue();
        assertThat(TimeSlots.of(null, Map.of("SSH", "hourly")).with(ProfileTypes.of(Map.of("SSH", "structural"))).isStructure(data)).isTrue();
        assertThat(slots.with(ProfileTypes.of(Map.of("SSH", "schedule"))).isStructure(data("boundary", CimHeaderForm.FULL_MODEL, null, null))).isTrue();
    }
}
