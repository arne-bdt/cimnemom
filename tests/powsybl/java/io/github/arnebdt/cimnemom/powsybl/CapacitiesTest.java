package io.github.arnebdt.cimnemom.powsybl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.powsybl.cgmes.conformity.Cgmes3Catalog;
import com.powsybl.iidm.network.Bus;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.VoltageLevel;
import com.powsybl.iidm.serde.NetworkSerDe;
import com.powsybl.loadflow.LoadFlow;
import com.powsybl.loadflow.LoadFlowParameters;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Compares the free capacity with separate power flows. */
// [utest->dsn~powsybl-capacity~1]
class CapacitiesTest {

    private static final double MAXIMUM = 200;
    private final LoadFlowParameters parameters = Parameters.of(Map.of());
    private Network network;

    @BeforeEach
    void load() {
        var options = new Properties();
        options.put("iidm.import.cgmes.cgm-with-subnetworks", "false");
        network = Network.read(Cgmes3Catalog.svedala().dataSource(), options);
        assertThat(LoadFlow.run(network, parameters).isFullyConverged()).isTrue();
    }

    private Capacities.Report examine(boolean isGeneration, double lowest, double highest, int count) {
        try (var threads = new SharedThreads(count)) {
            return Capacities.examine(network, parameters, new Capacities.Options(isGeneration, MAXIMUM, 0.95, lowest, highest), threads, (done, all) -> { });
        }
    }

    private static Map<String, Double> violations(Network grid) {
        return Limits.of(grid).violations().stream().collect(Collectors.toMap(item -> item.object() + item.kind(), Limits.Violation::value));
    }

    /** True if a violation is new, or clearly larger than without the new connection. */
    private static boolean isWorse(Network grid, Map<String, Double> base) {
        return Limits.of(grid).violations().stream().anyMatch(item -> {
            var known = base.get(item.object() + item.kind());
            return known == null || (item.kind() == Limits.Kind.LOW_VOLTAGE ? item.value() < known * 0.999 : item.value() > known * (item.kind() == Limits.Kind.OVERLOAD ? 1.01 : 1.001));
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void eachCapacityAgreesWithSeparatePowerFlows(boolean isGeneration) {
        var base = violations(network);
        var levels = new HashMap<String, VoltageLevel>();
        network.getVoltageLevels().forEach(level -> levels.put(TripleWriter.identifier(level.getId()).getURI(), level));
        var report = examine(isGeneration, 0, 1000, 4);
        assertThat(report.capacities()).hasSizeGreaterThan(90).isSortedAccordingTo((a, b) -> Double.compare(a.capacity(), b.capacity()));
        int compared = 0;
        int different = 0;
        for (var item : report.capacities()) {
            var original = levels.get(item.object());
            if (item.limit() == null || original.getBusView().getBusStream().filter(Bus::isInMainSynchronousComponent).count() != 1 || compared >= 40) {
                continue;
            }
            compared++;
            var bus = original.getBusView().getBusStream().filter(Bus::isInMainSynchronousComponent).findFirst().orElseThrow();
            int node = bus.getConnectedTerminalStream().findFirst().orElseThrow().getNodeBreakerView().getNode();
            // Slightly less power is possible, and slightly more is not.
            for (double factor : new double[] {0.97, 1.05}) {
                var copy = NetworkSerDe.copy(network);
                var level = copy.getVoltageLevel(original.getId());
                int next = level.getNodeBreakerView().getMaximumNodeIndex() + 1;
                level.getNodeBreakerView().newInternalConnection().setNode1(node).setNode2(next).add();
                double power = (isGeneration ? -1 : 1) * (item.capacity() * factor + (factor < 1 ? -0.1 : 0.2));
                level.newLoad().setId("new").setNode(next).setP0(power).setQ0(power * Math.tan(Math.acos(0.95))).add();
                if (LoadFlow.run(copy, parameters).isFullyConverged() ? isWorse(copy, base) != factor > 1 : factor < 1) {
                    different++;
                }
            }
        }
        assertThat(compared).isEqualTo(40);
        // Near the tolerance of a violation that exists before, a separate power flow can decide differently.
        assertThat(different).isLessThanOrEqualTo(2);
    }

    @Test
    void examinesOnlyTheSelectedVoltagesAndDoesNotChangeTheGrid() {
        var loads = network.getLoadCount();
        var one = examine(false, 380, 500, 1);
        assertThat(one.capacities()).isNotEmpty().allMatch(item -> item.nominalVoltage() >= 380 && item.nominalVoltage() <= 500 && item.capacity() <= MAXIMUM);
        assertThat(network.getLoadCount()).isEqualTo(loads);
        // The number of threads has no effect on the result.
        var many = examine(false, 380, 500, 4);
        assertThat(many).usingRecursiveComparison().withEqualsForType((a, b) -> Math.abs(a - b) < 0.2, Double.class).isEqualTo(one);
        assertThat(examine(false, 600, 700, 1).capacities()).isEmpty();
    }

    @Test
    void canStop() {
        try (var threads = new SharedThreads(2)) {
            assertThatThrownBy(() -> Capacities.examine(network, parameters, new Capacities.Options(false, MAXIMUM, 1, 0, 1000), threads, (done, all) -> {
                throw new CancellationException();
            })).isInstanceOf(CancellationException.class);
        }
    }

    @ParameterizedTest
    @ValueSource(doubles = {0, 0.05, 0.7, 3, 47, 180, 499})
    void theSearchNeedsFewSteps(double capacity) {
        for (double exponent : new double[] {1, 1.3}) {
            var count = new AtomicInteger();
            var result = new Capacities.Search(500).run(power -> {
                count.incrementAndGet();
                double value = Math.pow(power / Math.max(capacity, 0.01), exponent) * 100;
                return value <= 100 ? null : new Capacities.Result(0, new Limits.Violation("line", "line", Limits.Kind.OVERLOAD, value, 100, "A", value, null), false);
            });
            assertThat(result.capacity()).isLessThanOrEqualTo(capacity).isGreaterThan(capacity * 0.98 - 0.2);
            assertThat(count.get()).as("%s ^ %s", capacity, exponent).isLessThanOrEqualTo(exponent == 1 ? 8 : 12);
        }
        assertThat(new Capacities.Search(500).run(power -> null).capacity()).isEqualTo(500);
        assertThat(new Capacities.Search(500).run(power -> power < 20 ? null : new Capacities.Result(0, null, true)).capacity()).isBetween(19.6, 20.0);
    }

    @Test
    void rejectsImpossibleParameters() {
        assertThat(Parameters.capacities(Map.of("capacityKind", "GENERATION")).isGeneration()).isTrue();
        for (var wrong : new String[] {"capacityMaximum=0", "capacityPowerFactor=0", "capacityPowerFactor=1.1"}) {
            assertThatThrownBy(() -> Parameters.capacities(Map.of(wrong.split("=")[0], wrong.split("=")[1]))).isInstanceOf(VersionException.class);
        }
    }
}
