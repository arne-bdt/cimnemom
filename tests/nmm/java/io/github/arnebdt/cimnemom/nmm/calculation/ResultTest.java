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

// [utest->dsn~calculations~9]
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
        assertThat(outages.outages()).hasSize(10).first().extracting(Outage::object).isEqualTo("urn:0");
        assertThat(outages.capacities()).isNull();
        assertThat(outages.leftOut()).isEqualTo(110);
        // The list of the calculations contains no reports.
        assertThat(outages.withoutReport().outages()).isNull();
        var places = new Result(true, List.of(), null, null, places(120), Map.of(), null).limited(100);
        assertThat(places.capacities()).hasSize(100);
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

    @Test
    void eachTimeKeepsItsFirstEntry() {
        assertThat(new Result(true, List.of(), List.of(), outages(3), null, Map.of(), null).limited(1).outages()).hasSize(1);
    }
}
