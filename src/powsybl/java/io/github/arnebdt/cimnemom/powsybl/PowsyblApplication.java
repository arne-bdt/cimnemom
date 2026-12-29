package io.github.arnebdt.cimnemom.powsybl;

import io.github.arnebdt.cimnemom.settings.SettingsConfiguration;
import io.github.arnebdt.cimnemom.web.AccessFilter;
import io.github.arnebdt.cimnemom.web.AccessSettings;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

/** Calculates power flows for the NMM service. */
@SpringBootApplication
@Import(SettingsConfiguration.class)
@EnableConfigurationProperties({PowsyblSettings.class, AccessSettings.class})
public class PowsyblApplication {

    /** The settings are in powsybl.properties. */
    public static SpringApplicationBuilder application() {
        return new SpringApplicationBuilder(PowsyblApplication.class).properties("spring.config.name=powsybl");
    }

    public static void main(String[] args) {
        application().run(args);
    }

    @Bean
    AccessFilter accessFilter(AccessSettings settings) {
        return new AccessFilter(settings);
    }
}
