package io.github.arnebdt.cimnemom.nmm.calculation;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.arnebdt.cimnemom.nmm.calculation.ModuleClient.Capacity;
import io.github.arnebdt.cimnemom.nmm.calculation.ModuleClient.Outage;
import io.github.arnebdt.cimnemom.nmm.calculation.ModuleClient.Result;
import io.github.arnebdt.cimnemom.nmm.calculation.ModuleClient.Value;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

// [utest->dsn~calculations~10]
class ResultTest {

    private static List<Outage> outages(int number) {
        return IntStream.range(0, number).mapToObj(i -> new Outage("urn:" + i, "Line " + i, "LINE", "SOLVED", 0, 0, 0, List.of())).toList();
    }

    private static List<Capacity> places(int number) {
        return IntStream.range(0, number).mapToObj(i -> new Capacity("urn:" + i, "Place " + i, 110, i, null, "LIMIT")).toList();
    }

    @Test
    void aShortReportIsComplete() {
        var result = new Result(true, List.of(), List.of(), outages(20), null, Map.of(), null);
        assertThat(result.limited(20)).isSameAs(result);
        assertThat(result.leftOut()).isNull();
    }

    @Test
    void aLongReportTellsTheNumberOfTheAbsentEntries() {
        var outages = new Result(true, List.of(), List.of(), outages(120), null, Map.of(), null).limited(100);
        assertThat(outages.outages()).hasSize(100).first().extracting(Outage::object).isEqualTo("urn:0");
        assertThat(outages.capacities()).isNull();
        assertThat(outages.leftOut()).isEqualTo(20);
        // The list of the calculations contains no reports.
        assertThat(outages.withoutReport().outages()).isNull();
        var places = new Result(true, List.of(), null, null, places(120), Map.of(), null).limited(100);
        assertThat(places.capacities()).hasSize(100);
        assertThat(places.withoutReport().capacities()).isNull();
        assertThat(places.leftOut()).isEqualTo(20);
    }

    /** A workflow tells these numbers. A smaller number would look like a better grid. */
    @Test
    void theNumbersContainTheAbsentEntries() {
        var values = List.of(new Value("Outages with a problem", "500", null), new Value("Examined places", "none", null));
        var outages = new Result(true, values, List.of(), outages(120), null, Map.of(), null);
        assertThat(outages.allOutages()).isEqualTo(500);
        assertThat(outages.allPlaces()).isZero();
        var places = new Result(true, values, List.of(), null, places(120), Map.of(), null).limited(100);
        assertThat(places.allPlaces()).isEqualTo(120);
        assertThat(places.allOutages()).isZero();
    }

    /** The number of the violated limits for each outage has a setting in the module. */
    // [utest->dsn~capability-limits~1]
    @Test
    void anOutageWithManyLimitsNeedsMoreSpace() {
        var limit = new ModuleClient.Violation("urn:l", "L", "OVERLOAD", 2, 1, "A", 200, null);
        var outages = IntStream.range(0, 5).mapToObj(i -> new Outage("urn:" + i, "Line " + i, "LINE", "SOLVED", 0, 0, 24, java.util.Collections.nCopies(24, limit))).toList();
        var result = new Result(true, List.of(), List.of(), outages, null, Map.of(), null);
        assertThat(result.limited(125)).isSameAs(result);
        assertThat(result.limited(124).outages()).hasSize(4);
        assertThat(result.limited(74).outages()).hasSize(2);
        assertThat(result.limited(74).leftOut()).isEqualTo(3);
    }

    @Test
    void eachTimeKeepsItsFirstEntry() {
        assertThat(new Result(true, List.of(), List.of(), outages(3), null, Map.of(), null).limited(1).outages()).hasSize(1);
    }
}
