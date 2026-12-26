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
        assertThat(slots.covers(data("model", CimHeaderForm.DATASET, "2026-01-01T00:00:00Z", null), time)).isFalse();
        assertThat(TimeSlots.NONE.covers(data("model", CimHeaderForm.DATASET, "2026-01-01T00:00:00Z", null), time)).isTrue();
        assertThat(TimeSlots.NONE.covers(model("2026-01-01T01:00:00Z"), time)).isFalse();
        assertThat(slots.covers(model(null), time)).isTrue();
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
}
