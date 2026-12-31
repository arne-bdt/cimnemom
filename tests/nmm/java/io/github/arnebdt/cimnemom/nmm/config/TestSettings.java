package io.github.arnebdt.cimnemom.nmm.config;

import java.io.IOException;
import java.util.Map;
import java.util.Properties;
import java.util.stream.Collectors;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

/** The settings for a test without a complete service. */
public final class TestSettings {

    private TestSettings() {
    }

    /** The settings from the file that the program supplies. */
    public static NmmSettings supplied() throws IOException {
        var values = new Properties();
        try (var in = NmmSettings.class.getResourceAsStream("/nmm.properties")) {
            values.load(in);
        }
        return with(values.stringPropertyNames().stream().collect(Collectors.toMap(name -> name, values::getProperty)));
    }

    /** @param values the settings that are different from their defaults */
    public static NmmSettings with(Map<String, String> values) {
        return new Binder(new MapConfigurationPropertySource(values)).bindOrCreate("nmm", NmmSettings.class);
    }
}
