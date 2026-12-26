package io.github.arnebdt.cimnemom.powsybl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import com.powsybl.cgmes.conformity.Cgmes3Catalog;
import com.powsybl.iidm.network.Generator;
import com.powsybl.iidm.network.Identifiable;
import com.powsybl.iidm.network.Line;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.TwoWindingsTransformer;
import com.powsybl.iidm.serde.NetworkSerDe;
import com.powsybl.loadflow.LoadFlow;
import com.powsybl.loadflow.LoadFlowParameters;
import com.powsybl.loadflow.LoadFlowResult;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Compares outages with separate power flows. */
// [utest->dsn~powsybl-outages~1]
class OutagesTest {

    private final ExecutorService threads = Executors.newCachedThreadPool();
    private final LoadFlowParameters parameters = Parameters.of(Map.of());
    private Network network;

    @BeforeEach
    void load() {
        var options = new Properties();
        options.put("iidm.import.cgmes.cgm-with-subnetworks", "false");
        network = Network.read(Cgmes3Catalog.svedala().dataSource(), options);
        assertThat(LoadFlow.run(network, parameters).isFullyConverged()).isTrue();
    }

    @AfterEach
    void stop() {
        threads.shutdownNow();
    }

    private Outages.Report examine(EnumSet<Outages.Kind> kinds, double voltage, int count) {
        return Outages.examine(network, parameters, new Outages.Options(kinds, voltage, false), count, threads, (done, all) -> { });
    }

    private static int number(Outages.Report report, String name) {
        return report.values().stream().filter(value -> value.name().equals(name)).mapToInt(value -> Integer.parseInt(value.value())).findFirst().orElseThrow();
    }

    /** The grid without this element. */
    private Network without(Identifiable<?> element) {
        var copy = NetworkSerDe.copy(network);
        switch (copy.getIdentifiable(element.getId())) {
            case Line line -> line.remove();
            case TwoWindingsTransformer transformer -> transformer.remove();
            case Generator generator -> generator.remove();
            default -> throw new IllegalArgumentException(element.getId());
        }
        return copy;
    }

    @Test
    void eachOutageAgreesWithASeparatePowerFlow() {
        var report = examine(EnumSet.allOf(Outages.Kind.class), 0, 4);
        assertThat(number(report, "Examined outages")).isGreaterThan(150);
        var objects = new HashMap<String, Identifiable<?>>();
        network.getIdentifiables().forEach(item -> objects.put(TripleWriter.identifier(item.getId()).getURI(), item));
        int solved = 0;
        int unsolved = 0;
        int compared = 0;
        for (var outage : report.outages()) {
            var element = objects.get(outage.object());
            if (!(element instanceof Line || element instanceof TwoWindingsTransformer || element instanceof Generator)) {
                continue;
            }
            var separate = without(element);
            // A separate power flow does not know the base case. Without the correction in this module, OpenLoadFlow finds too few solutions.
            boolean isSolved = LoadFlow.run(separate, parameters).getComponentResults().getFirst().getStatus() == LoadFlowResult.ComponentResult.Status.CONVERGED;
            assertThat(outage.status() == Outages.Status.SOLVED).as(outage.name()).isEqualTo(isSolved);
            if (!isSolved) {
                unsolved++;
                continue;
            }
            solved++;
            var expected = new HashMap<String, Limits.Violation>();
            Limits.of(separate).violations().forEach(item -> expected.put(item.object() + item.kind(), item));
            for (var item : outage.violations()) {
                compared++;
                assertThat(expected).as("%s: %s", outage.name(), item).containsKey(item.object() + item.kind());
                assertThat(item.value()).as("%s: %s", outage.name(), item).isCloseTo(expected.get(item.object() + item.kind()).value(), within(0.03 * item.value()));
            }
        }
        assertThat(List.of(solved, unsolved, compared)).allMatch(count -> count > 15);
        // The number of threads has no effect on the result.
        assertThat(examine(EnumSet.allOf(Outages.Kind.class), 0, 1)).usingRecursiveComparison().withEqualsForType((a, b) -> Math.abs(a - b) < 0.06, Double.class).isEqualTo(report);
    }

    @Test
    void examinesOnlyTheSelectedElements() {
        var lines = examine(EnumSet.of(Outages.Kind.LINE), 0, 1);
        // The exchange over a line to a different grid is not a load without a supply.
        assertThat(lines.outages()).filteredOn(outage -> outage.name().contains("SD_BO") || outage.name().contains("SD-BO")).allMatch(outage -> outage.lostLoad() == 0);
        assertThat(lines.outages()).isNotEmpty().allMatch(outage -> outage.kind() == Outages.Kind.LINE);
        assertThat(number(examine(EnumSet.of(Outages.Kind.LINE), 380, 1), "Examined outages")).isPositive().isLessThan(number(lines, "Examined outages"));
        assertThat(number(examine(EnumSet.noneOf(Outages.Kind.class), 0, 1), "Examined outages")).isZero();
    }

    @Test
    void theQuickCalculationFindsTheSameSolutions() {
        var all = EnumSet.allOf(Outages.Kind.class);
        var quick = Outages.examine(network, parameters, new Outages.Options(all, 0, true), 4, threads, (done, count) -> { });
        assertThat(number(quick, "Outages without a solution")).isEqualTo(number(examine(all, 0, 4), "Outages without a solution"));
    }

    @Test
    void canStop() {
        var count = new AtomicInteger();
        assertThatThrownBy(() -> Outages.examine(network, parameters, new Outages.Options(EnumSet.allOf(Outages.Kind.class), 0, false), 4, threads, (done, all) -> {
            if (count.incrementAndGet() > 10) {
                throw new CancellationException();
            }
        })).isInstanceOf(CancellationException.class);
        assertThat(count.get()).isLessThan(30);
    }
}
