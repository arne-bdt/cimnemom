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
        var wrong = Map.ofEntries(Map.entry("nmm.max-import-size", "-1"), Map.entry("nmm.import-memory", "1000TB"), Map.entry("nmm.parallel-imports", "0"), Map.entry("nmm.max-queries", "0"), Map.entry("nmm.import-threads", "0"), Map.entry("nmm.import-largest-file", "3GB"),
                Map.entry("nmm.store-timeout", "0s"), Map.entry("nmm.workflow-retention", "331d"), Map.entry("nmm.workflow-lease", "10ms"), Map.entry("nmm.max-calculations", "20000"),
                Map.entry("nmm.import-sequence-wait", "0s"), Map.entry("nmm.import-sequence-kept", "2d"), Map.entry("nmm.page-imports", "0"),
                Map.entry("nmm.calculation-entries", "999"), Map.entry("nmm.project-references", "0"));
        wrong.forEach((name, value) -> assertThatThrownBy(() -> bind("nmm", NmmSettings.class, Map.of(name, value))).rootCause()
                .hasMessageStartingWith("The setting " + name + " has the value ").hasMessageContaining("It must be from "));
        assertThatThrownBy(() -> bind("nmm", NmmSettings.class, Map.of("nmm.workflow-retention", "331d"))).rootCause()
                .hasMessage("The setting nmm.workflow-retention has the value 331d. It must be from 0s to 330d.");
    }

    // [utest->dsn~page-limits~1]
    // [utest->dsn~limit-settings~1]
    @Test
    void aLimitOfThePagesHasARange() {
        assertThat(bind("nmm.ui", PageLimits.class, Map.of())).isEqualTo(new PageLimits(10_000, 5000, 20));
        assertThat(bind("nmm.ui", PageLimits.class, Map.of("nmm.ui.max-found", "7", "nmm.ui.max-findings", "8", "nmm.ui.max-reports", "9"))).isEqualTo(new PageLimits(7, 8, 9));
        for (var name : new String[] {"max-found", "max-findings", "max-reports"}) {
            assertThatThrownBy(() -> bind("nmm.ui", PageLimits.class, Map.of("nmm.ui." + name, "0"))).rootCause()
                    .hasMessageStartingWith("The setting nmm.ui." + name + " has the value 0. It must be from 1 to ");
        }
    }

    // [utest->dsn~import-reading~2]
    @Test
    void theThreadsComeFromTheProcessors() {
        int processors = Runtime.getRuntime().availableProcessors();
        var settings = bind("nmm", NmmSettings.class, Map.of("nmm.import-memory", "80MB", "nmm.database.url", "memory:"));
        assertThat(settings.importThreads()).isEqualTo(processors);
        assertThat(settings.parallelImports()).isEqualTo(Math.max(4, processors / 8));
        assertThat(settings.validationThreads()).isEqualTo(Math.max(2, processors / 4));
        assertThat(settings.workflowThreads()).isEqualTo(Math.max(8, processors / 2));
        assertThat(settings.importLargestFile().toMegabytes()).isEqualTo(10);
        assertThat(settings.database().pool()).isGreaterThanOrEqualTo(10);
        assertThat(bind("nmm", NmmSettings.class, Map.of("nmm.workflow-threads", "60", "nmm.database.url", "memory:")).database().pool()).isEqualTo(30);
    }

    // [utest->dsn~import-sequence~1]
    // [utest->dsn~ui-parallel-imports~1]
    @Test
    void aPageSendsNotMoreFilesThanTheServiceReads() {
        assertThat(bind("nmm", NmmSettings.class, Map.of()).pageImports()).isEqualTo(3);
        assertThat(bind("nmm", NmmSettings.class, Map.of("nmm.parallel-imports", "1")).pageImports()).isEqualTo(1);
        var many = bind("nmm", NmmSettings.class, Map.of("nmm.parallel-imports", "5", "nmm.page-imports", "6"));
        assertThat(many.pageImports()).isEqualTo(6);
        assertThat(many.disagreements()).singleElement().asString().contains("nmm.page-imports", "nmm.parallel-imports");
        assertThat(many.importSequenceWait()).isEqualTo(java.time.Duration.ofMinutes(1));
        assertThat(many.importSequenceKept()).isEqualTo(java.time.Duration.ofHours(1));
    }

    // [utest->dsn~limit-settings~1]
    @Test
    void aCalculationHasMoreTimeThanTheStore() {
        assertThat(bind("nmm", NmmSettings.class, Map.of()).disagreements()).isEmpty();
        assertThat(bind("nmm", NmmSettings.class, Map.of("nmm.calculation-timeout", "1m")).disagreements()).singleElement().asString().contains("nmm.store-timeout");
    }

    // [utest->dsn~limit-settings~1]
    @Test
    void theImportsLeaveMemoryForOtherWork() {
        // The parts of results need another quarter.
        var most = Runtime.getRuntime().maxMemory() / 10 * 6 + "B";
        assertThat(bind("nmm", NmmSettings.class, Map.of("nmm.import-memory", most)).disagreements()).singleElement().asString()
                .contains("nmm.import-memory together with work.result-memory");
    }
}
