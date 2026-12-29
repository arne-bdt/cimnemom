package io.github.arnebdt.cimnemom.nmm.config;

import java.util.Map;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

/** The settings for a test without a complete service. */
public final class TestSettings {

    private TestSettings() {
    }

    /** @param values the settings that are different from their defaults */
    public static NmmSettings with(Map<String, String> values) {
        return new Binder(new MapConfigurationPropertySource(values)).bindOrCreate("nmm", NmmSettings.class);
    }
}
