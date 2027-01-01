package io.github.arnebdt.cimnemom.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.text.TextLimits;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

class AccessSettingsTest {

    private static AccessSettings bind(Map<String, String> values) {
        return new Binder(new MapConfigurationPropertySource(values)).bindOrCreate("access", AccessSettings.class);
    }

    // [utest->dsn~file-limits~2]
    // [utest->dsn~limit-settings~1]
    @Test
    void aLimitForTheTextsHasARange() {
        var wrong = Map.of("access.max-name-growth", "0", "access.max-warnings", "0", "access.max-value-size", "1KB", "access.max-xml-element-size", "1KB", "access.max-xml-depth", "5000",
                "access.max-xml-names", "0", "access.max-read-time", "0s", "access.min-read-speed", "0B");
        wrong.forEach((name, value) -> assertThatThrownBy(() -> bind(Map.of(name, value))).rootCause()
                .hasMessageStartingWith("The setting " + name + " has the value ").hasMessageContaining("It must be from "));
        // A program without settings has the same defaults.
        assertThat(bind(Map.of()).texts()).isEqualTo(TextLimits.current());
    }
}
