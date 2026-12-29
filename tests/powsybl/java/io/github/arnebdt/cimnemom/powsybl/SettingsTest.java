package io.github.arnebdt.cimnemom.powsybl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

// [utest->dsn~limit-settings~1]
class SettingsTest {

    /** The three services read the same file with common settings. This module has less memory than the store, and no work on large graphs. */
    @Test
    void aSettingOfTheOtherServicesDoesNotStopTheModule() {
        try (var module = PowsyblApplication.application().run("--server.port=0", "--work.result-memory=1000TB")) {
            assertThat(module.isRunning()).isTrue();
            assertThat(module.containsBean("workSettings")).isFalse();
        }
    }

    @Test
    void aLimitHasARange() {
        assertThatThrownBy(() -> PowsyblApplication.application().run("--server.port=0", "--powsybl.calculations=-1")).rootCause()
                .hasMessage("The setting powsybl.calculations has the value -1. It must be from 0 to 10000.");
        assertThatThrownBy(() -> PowsyblApplication.application().run("--server.port=0", "--powsybl.places=0")).rootCause()
                .hasMessage("The setting powsybl.places has the value 0. It must be from 1 to 1000000.");
    }
}
