package io.github.arnebdt.cimnemom.nmm.move;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import de.soptim.opencgmes.cimxml.graph.CimHeaderForm;
import io.github.arnebdt.cimnemom.nmm.context.Context;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.TimeSlots;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.move.MoveRequest.Place;
import io.github.arnebdt.cimnemom.nmm.move.MoveRequest.Selected;
import io.github.arnebdt.cimnemom.nmm.move.MoveRequest.Times;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;
import org.apache.jena.graph.Node;
import org.junit.jupiter.api.Test;

/** The search for the data of a move, for very many times. */
class ScopeTest {

    private static final Instant START = Instant.parse("2026-01-01T00:30:00Z");
    private static final int TIMES = 6000;
    private static final MoveRequest REQUEST = new MoveRequest(new Place("grid", "north"), new Place("grid", "south"), List.of(new Selected("urn:uuid:a", null)), null, Times.ALL, null);

    private final Map<Node, WorkingData> inputs = new LinkedHashMap<>();

    private static Instant hour(int number) {
        return START.plus(Duration.ofHours(number));
    }

    private WorkingData add(String profile, String owner, int hour, WorkingData... uses) {
        var part = new Part(Part.Kind.GRID, profile, owner, "").at(hour(hour));
        var data = new WorkingData(part, null, CimHeaderForm.FULL_MODEL, owner, hour(hour), null, null, List.of(uses).stream().map(item -> new WorkingData.Link(item.part().model(), null)).toList(),
                List.of(), List.of(), null, null);
        inputs.put(part.model(), data);
        return data;
    }

    private static Context context(Instant time, List<WorkingData> data) {
        return new Context(null, time, data.stream().map(item -> new Context.Chosen(item, true, false, "", null, null)).toList(), List.of(), List.of(), List.of(), List.of(), false);
    }

    // [utest->dsn~move-times~2]
    @Test
    void someThousandTimesNeedLittleTime() {
        var equipment = List.of(add("EQ", "north", 0), add("EQ", "south", 0));
        var data = new LinkedHashMap<Instant, List<WorkingData>>();
        IntStream.range(0, TIMES).forEach(i -> {
            var all = new ArrayList<>(equipment);
            equipment.forEach(item -> all.add(add("SSH", item.part().owner(), i, item)));
            data.put(hour(i), all);
        });
        // One time is an own case: the equipment applies to all times, thus the last one brings all others.
        for (var times : Times.values()) {
            var request = new MoveRequest(REQUEST.from(), REQUEST.to(), REQUEST.objects(), null, times, null);
            assertTimeoutPreemptively(Duration.ofSeconds(20), () -> {
                var scope = Scope.of(request, inputs, TimeSlots.of(null, Map.of("EQ", "global", "SSH", "hourly")), hour(TIMES - 1), Set.of(), time -> context(time, data.get(time)));
                assertThat(scope.times()).hasSize(TIMES);
                assertThat(scope.pairs()).hasSize(TIMES + 1).allSatisfy((from, targets) -> assertThat(targets).hasSize(1));
                assertThat(scope.targets()).hasSize(TIMES + 1);
            });
        }
    }
}
