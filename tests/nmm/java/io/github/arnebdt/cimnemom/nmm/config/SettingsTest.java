package io.github.arnebdt.cimnemom.nmm.config;

import io.github.arnebdt.cimnemom.nmm.access.LoginSettings;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** An incorrect setting must stop the start. Otherwise the operator thinks that the service protects the data. */
class SettingsTest {

    private static <T> T bind(String prefix, Class<T> type, Map<String, String> values) {
        return new Binder(new MapConfigurationPropertySource(values)).bindOrCreate(prefix, type);
    }

    // [utest->dsn~internal-profiles~1]
    @Test
    void anInternalProfileNeedsItsShortName() {
        for (var wrong : new String[] {"*", "http://example.org/Profile/1.0", "TSM,a b"}) {
            assertThatThrownBy(() -> bind("nmm", NmmSettings.class, Map.of("nmm.internal-profiles", wrong))).rootCause()
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("nmm.internal-profiles");
        }
        assertThat(bind("nmm", NmmSettings.class, Map.of("nmm.internal-profiles", "TSM, ,ABC, TSM")).internalProfiles()).containsExactly("ABC", "TSM");
    }

    // [utest->dsn~login~1]
    @Test
    void aLoginNeedsTheSecretOfTheService() {
        for (var secret : new String[] {"", " \n"}) {
            assertThatThrownBy(() -> bind("nmm.login", LoginSettings.class, Map.of("nmm.login.issuer", "https://example.org/realms/a", "nmm.login.client-secret", secret))).rootCause()
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("nmm.login.client-secret");
        }
        var login = bind("nmm.login", LoginSettings.class, Map.of("nmm.login.issuer", "https://example.org/realms/a/", "nmm.login.client-secret", "s\n"));
        assertThat(login).isEqualTo(new LoginSettings("https://example.org/realms/a", "https://example.org/realms/a", "cimnemom", "s", java.util.List.of("main")));
        assertThat(login.isEnabled()).isTrue();
        assertThat(bind("nmm.login", LoginSettings.class, Map.of()).isEnabled()).isFalse();
    }

    // [utest->dsn~limit-settings~1]
    @Test
    void aLimitHasARange() {
        var wrong = Map.ofEntries(Map.entry("nmm.max-import-size", "-1"), Map.entry("nmm.import-memory", "1000TB"), Map.entry("nmm.parallel-imports", "0"), Map.entry("nmm.max-queries", "0"),
                Map.entry("nmm.store-timeout", "0s"), Map.entry("nmm.workflow-retention", "331d"), Map.entry("nmm.workflow-lease", "10ms"), Map.entry("nmm.max-calculations", "20000"));
        wrong.forEach((name, value) -> assertThatThrownBy(() -> bind("nmm", NmmSettings.class, Map.of(name, value))).rootCause()
                .hasMessageStartingWith("The setting " + name + " has the value ").hasMessageContaining("It must be from "));
        assertThatThrownBy(() -> bind("nmm", NmmSettings.class, Map.of("nmm.workflow-retention", "331d"))).rootCause()
                .hasMessage("The setting nmm.workflow-retention has the value 331d. It must be from 0s to 330d.");
    }

    // [utest->dsn~limit-settings~1]
    @Test
    void aCalculationHasMoreTimeThanTheStore() {
        assertThat(bind("nmm", NmmSettings.class, Map.of()).disagreements()).isEmpty();
        assertThat(bind("nmm", NmmSettings.class, Map.of("nmm.calculation-timeout", "1m")).disagreements()).singleElement().asString().contains("nmm.store-timeout");
    }
}
