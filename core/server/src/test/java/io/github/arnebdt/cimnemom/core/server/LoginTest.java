package io.github.arnebdt.cimnemom.core.server;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import org.junit.jupiter.api.Test;

class LoginTest {

    @Test
    void theTestLoginIsNotOnByDefault() throws IOException {
        var settings = new Properties();
        try (var in = Files.newInputStream(Path.of("settings.properties"))) {
            settings.load(in);
        }
        assertThat(settings.getProperty("login.test")).isEmpty();
    }
}
