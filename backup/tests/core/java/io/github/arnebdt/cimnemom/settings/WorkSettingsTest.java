package io.github.arnebdt.cimnemom.settings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

// [utest->dsn~graph-tasks~2]
class WorkSettingsTest {

    private static WorkSettings bind(Map<String, String> values) {
        return new Binder(new MapConfigurationPropertySource(values)).bindOrCreate("work", WorkSettings.class);
    }

    @Test
    void theOtherValuesComeFromTheNumberOfThreads() {
        assertThat(bind(Map.of())).isEqualTo(WorkSettings.defaults());
        var many = bind(Map.of("work.threads", "64"));
        assertThat(many.requests()).isEqualTo(64);
        assertThat(many.parts()).isEqualTo(63);
        assertThat(many.tuning()).isEqualTo(new WorkSettings.Tuning(256, 512));
        var one = bind(Map.of("work.threads", "1"));
        assertThat(one.backgroundThreads()).isEqualTo(1);
        assertThat(one.parts()).isEqualTo(1);
        assertThat(one.tuning()).isEqualTo(new WorkSettings.Tuning(4, 64));
        assertThat(bind(Map.of("work.tuning.locks", "3")).tuning().locks()).isEqualTo(3);
    }

    // [utest->dsn~limit-settings~1]
    @Test
    void theBackgroundHasNotMoreThanAllThreads() {
        assertThatThrownBy(() -> bind(Map.of("work.threads", "4", "work.background-threads", "5"))).rootCause()
                .hasMessage("The setting work.background-threads has the value 5. It must be from 1 to 4.");
        for (var name : new String[] {"work.threads", "work.requests", "work.result-memory", "work.tuning.open-parts", "work.tuning.locks"}) {
            assertThatThrownBy(() -> bind(Map.of(name, "0"))).rootCause().hasMessageStartingWith("The setting " + name + " has the value 0");
        }
    }
}
