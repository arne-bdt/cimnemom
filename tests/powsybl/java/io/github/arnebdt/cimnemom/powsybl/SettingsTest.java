package io.github.arnebdt.cimnemom.powsybl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

// [utest->dsn~limit-settings~1]
class SettingsTest {

    /** The three services read the same file with common settings. This module has less memory than the store, and no work on large graphs. */
    @Test
    void aSettingOfTheOtherServicesDoesNotStopTheModule() {
        synchronized (TestServices.LOG) {
            try (var module = PowsyblApplication.application().run("--server.port=0", "--work.result-memory=1000TB")) {
                assertThat(module.isRunning()).isTrue();
                assertThat(module.containsBean("workSettings")).isFalse();
            }
        }
    }

    @Test
    void aLimitHasARange() {
        synchronized (TestServices.LOG) {
            assertThatThrownBy(() -> PowsyblApplication.application().run("--server.port=0", "--powsybl.calculations=-1")).rootCause()
                    .hasMessage("The setting powsybl.calculations has the value -1. It must be from 0 to 10000.");
            assertThatThrownBy(() -> PowsyblApplication.application().run("--server.port=0", "--powsybl.places=0")).rootCause()
                    .hasMessage("The setting powsybl.places has the value 0. It must be from 1 to 1000000.");
        }
    }

    static PowsyblSettings with(Map<String, String> values) {
        return new Binder(new MapConfigurationPropertySource(values)).bindOrCreate("powsybl", PowsyblSettings.class);
    }

    // [utest->dsn~capability-limits~1]
    @Test
    void eachLimitOfTheCalculationsHasARange() {
        for (var name : List.of("reports", "report-threads", "query-threads", "uploads", "waiting-results", "report-entries", "kept", "parallel-from", "max-violations", "max-outages", "max-outage-violations")) {
            assertThatThrownBy(() -> with(Map.of("powsybl." + name, "0"))).rootCause().hasMessageStartingWith("The setting powsybl." + name + " has the value 0. It must be from ");
        }
        for (var name : List.of("status-wait", "progress-interval")) {
            assertThatThrownBy(() -> with(Map.of("powsybl." + name, "2h"))).rootCause().hasMessageStartingWith("The setting powsybl." + name + " has the value ");
        }
    }

    // [utest->dsn~capability-limits~1]
    // [utest->dsn~calculation-module-interface~10]
    @Test
    void theDescriptionContainsTheLimits() {
        int processors = Runtime.getRuntime().availableProcessors();
        var defaults = with(Map.of());
        assertThat(defaults.reportThreads()).isEqualTo(Math.max(2, processors / 2));
        assertThat(defaults.uploads()).isEqualTo(defaults.calculations());
        var settings = with(Map.of("powsybl.calculations", "7", "powsybl.max-outages", "12", "powsybl.status-wait", "5s"));
        assertThat(settings.uploads()).isEqualTo(7);
        assertThat(settings.waitingResults()).isEqualTo(14);
        assertThat(settings.limits()).contains(new PowsyblSettings.Limit("powsybl.calculations", 7, null), new PowsyblSettings.Limit("powsybl.max-outages", 12, null),
                new PowsyblSettings.Limit("powsybl.max-violations", 50, null), new PowsyblSettings.Limit("powsybl.status-wait", 5, "s"));
    }
}
