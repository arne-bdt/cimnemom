package io.github.arnebdt.cimnemom.nmm.config;

import io.github.arnebdt.cimnemom.nmm.access.LoginSettings;
import io.github.arnebdt.cimnemom.nmm.model.ProfileType;
import io.github.arnebdt.cimnemom.nmm.model.TypeProposals;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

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
        assertThat(login).isEqualTo(new LoginSettings("https://example.org/realms/a", "https://example.org/realms/a", "cimnemom", "s", List.of("main")));
        assertThat(login.isEnabled()).isTrue();
        assertThat(bind("nmm.login", LoginSettings.class, Map.of()).isEnabled()).isFalse();
    }

    // [utest->dsn~limit-settings~1]
    @Test
    void aLimitHasARange() {
        var wrong = Map.ofEntries(Map.entry("nmm.max-import-size", "-1"), Map.entry("nmm.import-memory", "1000TB"), Map.entry("nmm.parallel-imports", "0"), Map.entry("nmm.max-queries", "0"), Map.entry("nmm.import-threads", "0"), Map.entry("nmm.import-largest-file", "3GB"),
                Map.entry("nmm.store-timeout", "0s"), Map.entry("nmm.workflow-retention", "331d"), Map.entry("nmm.workflow-lease", "10ms"), Map.entry("nmm.max-calculations", "20000"), Map.entry("nmm.max-validations", "0"), Map.entry("nmm.max-check-size", "2MB"),
                Map.entry("nmm.import-sequence-wait", "0s"), Map.entry("nmm.import-sequence-kept", "2d"), Map.entry("nmm.page-imports", "0"),
                Map.entry("nmm.max-imports", "0"), Map.entry("nmm.max-import-files", "0"), Map.entry("nmm.min-import-speed", "0B"), Map.entry("nmm.import-speed-time", "0s"),
                Map.entry("nmm.calculation-entries", "999"), Map.entry("nmm.project-references", "0"), Map.entry("nmm.missing-objects", "0"), Map.entry("nmm.file-cache-time", "366d"));
        wrong.forEach((name, value) -> assertThatThrownBy(() -> bind("nmm", NmmSettings.class, Map.of(name, value))).rootCause()
                .hasMessageStartingWith("The setting " + name + " has the value ").hasMessageContaining("It must be from "));
        assertThatThrownBy(() -> bind("nmm", NmmSettings.class, Map.of("nmm.workflow-retention", "331d"))).rootCause()
                .hasMessage("The setting nmm.workflow-retention has the value 331d. It must be from 0s to 330d.");
    }

    // [utest->dsn~move-limits~2]
    @Test
    void theSettingsForMovesHaveACheck() {
        assertThat(bind("nmm", NmmSettings.class, Map.of()).moves()).isEqualTo(new MoveLimits(List.of("Equipment.EquipmentContainer", "^RegulatingCondEq.RegulatingControl",
                "^TapChanger.TapChangerControl"), 10_000, 1_000_000, 1000, 1000, 10, null));
        assertThat(bind("nmm", NmmSettings.class, Map.of("nmm.moves.owners", " Own.Container, ,Own.Container")).moves().owners()).containsExactly("Own.Container");
        for (var name : new String[] {"max-objects", "max-statements", "max-users", "max-candidates", "max-proposals"}) {
            assertThatThrownBy(() -> bind("nmm", NmmSettings.class, Map.of("nmm.moves." + name, "0"))).rootCause()
                    .hasMessageStartingWith("The setting nmm.moves." + name + " has the value 0. It must be from ");
        }
        for (var wrong : new String[] {"Container", "http://example.org/Own.Container", "^"}) {
            assertThatThrownBy(() -> bind("nmm", NmmSettings.class, Map.of("nmm.moves.owners", wrong))).rootCause()
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("nmm.moves.owners");
        }
    }

    // [utest->dsn~page-limits~5]
    // [utest->dsn~limit-settings~1]
    @Test
    void aLimitOfThePagesHasARange() {
        assertThat(bind("nmm.ui", PageLimits.class, Map.of())).isEqualTo(new PageLimits(10_000, 5000, 20, 6, 100, 5_000_000, 1000, 7, 60));
        assertThat(bind("nmm.ui", PageLimits.class, Map.of("nmm.ui.max-found", "7", "nmm.ui.max-findings", "8", "nmm.ui.max-reports", "9",
                "nmm.ui.parallel-times", "2", "nmm.ui.max-columns", "3", "nmm.ui.max-values", "4", "nmm.ui.max-substations", "5", "nmm.ui.near-days", "6", "nmm.ui.grid-check-seconds", "30")))
                .isEqualTo(new PageLimits(7, 8, 9, 2, 3, 4, 5, 6, 30));
        for (var name : new String[] {"max-found", "max-findings", "max-reports", "parallel-times", "max-columns", "max-values", "max-substations", "near-days"}) {
            assertThatThrownBy(() -> bind("nmm.ui", PageLimits.class, Map.of("nmm.ui." + name, "0"))).rootCause()
                    .hasMessageStartingWith("The setting nmm.ui." + name + " has the value 0. It must be from 1 to ");
        }
        // A page must not ask all the time.
        assertThatThrownBy(() -> bind("nmm.ui", PageLimits.class, Map.of("nmm.ui.grid-check-seconds", "1"))).rootCause().hasMessageContaining("from 5 to ");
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
    // [utest->dsn~import-places~1]
    @Test
    void aPageSendsNotMoreFilesThanTheServiceReads() {
        assertThat(bind("nmm", NmmSettings.class, Map.of()).pageImports()).isEqualTo(3);
        assertThat(bind("nmm", NmmSettings.class, Map.of("nmm.parallel-imports", "1")).pageImports()).isEqualTo(1);
        var many = bind("nmm", NmmSettings.class, Map.of("nmm.parallel-imports", "5", "nmm.page-imports", "6"));
        assertThat(many.pageImports()).isEqualTo(6);
        assertThat(many.disagreements()).singleElement().asString().contains("nmm.page-imports", "nmm.parallel-imports");
        // The files of one page always have a place.
        assertThat(many.maxImports()).isEqualTo(6);
        assertThat(bind("nmm", NmmSettings.class, Map.of("nmm.parallel-imports", "20")).maxImports()).isEqualTo(10);
        var few = bind("nmm", NmmSettings.class, Map.of("nmm.max-imports", "2"));
        assertThat(few.disagreements()).singleElement().asString().contains("nmm.page-imports", "nmm.max-imports");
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

    // [utest->dsn~capability-limits~1]
    // [utest->dsn~limit-settings~1]
    @Test
    void eachCapabilityHasItsLimits() {
        var wrong = Map.ofEntries(Map.entry("cache.commits", "0"), Map.entry("cache.revisions", "0"), Map.entry("cache.profiles", "0"), Map.entry("cache.schemas", "0"),
                Map.entry("cache.rule-sets", "0"), Map.entry("cache.roles", "0"), Map.entry("cache.missing-objects", "0"), Map.entry("cache.query-texts", "2GB"),
                Map.entry("comparisons.max-statements", "0"), Map.entry("comparisons.cache-statements", "0"), Map.entry("comparisons.kept", "0"),
                Map.entry("projects.check-threads", "0"), Map.entry("projects.rule-threads", "0"), Map.entry("projects.max-findings", "0"), Map.entry("projects.future-grids", "0"),
                Map.entry("projects.max-needs", "0"),
                Map.entry("calculations.max-times", "0"), Map.entry("calculations.kept", "0"), Map.entry("calculations.status-wait", "2h"), Map.entry("calculations.status-timeout", "0s"),
                Map.entry("calculations.start-timeout", "0s"), Map.entry("calculations.connect-timeout", "0s"), Map.entry("calculations.check-timeout", "2d"), Map.entry("calculations.max-check-answer", "99B"), Map.entry("calculations.user-wait", "0s"),
                Map.entry("calculations.workflow-wait", "2d"), Map.entry("calculations.parallel-stops", "0"), Map.entry("calculations.stop-time", "0s"),
                Map.entry("events.max-clients", "0"), Map.entry("events.heartbeat", "0s"), Map.entry("events.longest", "31d"), Map.entry("events.batch", "0"),
                Map.entry("engine.interval", "0s"), Map.entry("engine.steps-for-person", "0"), Map.entry("engine.cleaners", "0"), Map.entry("engine.batch", "0"),
                Map.entry("engine.cleanup-interval", "0s"), Map.entry("engine.interruptions", "0"), Map.entry("engine.interruption-pause", "2d"), Map.entry("engine.longest-pause", "0s"),
                Map.entry("engine.lock-wait", "0s"), Map.entry("engine.transaction-timeout", "0s"), Map.entry("engine.status-wait", "0s"), Map.entry("engine.request-interval", "0s"),
                Map.entry("engine.max-runs", "0"), Map.entry("engine.max-workflows", "0"), Map.entry("engine.max-size", "0B"), Map.entry("engine.max-steps", "0"),
                Map.entry("engine.max-inputs", "0"), Map.entry("engine.max-attempts", "0"), Map.entry("engine.max-problems", "0"), Map.entry("engine.longest-time", "31d"),
                Map.entry("archive.threads", "0"), Map.entry("archive.memory", "1MB"), Map.entry("archive.parallel-uploads", "0"), Map.entry("archive.upload-wait", "0s"),
                Map.entry("archive.max-upload-size", "0B"), Map.entry("archive.max-file-size", "0B"), Map.entry("archive.max-files", "0"), Map.entry("archive.max-header-size", "4MB"),
                Map.entry("archive.base-age", "-1s"), Map.entry("archive.run-timeout", "0s"), Map.entry("archive.max-runs", "0"), Map.entry("archive.max-sets", "0"),
                Map.entry("archive.max-times", "0"), Map.entry("archive.max-downloads", "0"),
                Map.entry("archive.max-uploads", "0"), Map.entry("archive.min-upload-speed", "0B"), Map.entry("archive.upload-speed-time", "0s"), Map.entry("archive.max-name-size", "2KB"),
                Map.entry("archive.max-xml-depth", "1"), Map.entry("archive.max-chain", "0"), Map.entry("archive.max-difference", "0"), Map.entry("archive.max-profiles", "0"),
                Map.entry("archive.longest-set", "0s"), Map.entry("archive.max-validity", "-1s"), Map.entry("archive.compared-period", "1s"), Map.entry("archive.max-newer-imports", "0"), Map.entry("archive.max-text-length", "0"));
        wrong.forEach((name, value) -> assertThatThrownBy(() -> TestSettings.with(Map.of("nmm." + name, value))).rootCause()
                .hasMessageStartingWith("The setting nmm." + name + " has the value ").hasMessageContaining("It must be from "));
        long limits = java.util.stream.Stream.of(CacheLimits.class, ComparisonLimits.class, ProjectLimits.class, CalculationLimits.class, EventLimits.class, EngineLimits.class, ArchiveLimits.class)
                .mapToLong(type -> type.getRecordComponents().length).sum() - 3;
        // Nobody can add a limit without a range. The two lists with the profiles of the archives and the folder of the supplied workflows are not limits.
        assertThat(wrong).hasSize((int) limits);
    }

    // [utest->dsn~capability-limits~1]
    @Test
    void theLimitsComeFromTheComputer() {
        int processors = Runtime.getRuntime().availableProcessors();
        long gigabytes = Runtime.getRuntime().maxMemory() >> 30;
        var settings = TestSettings.with(Map.of("nmm.workflow-threads", "40"));
        assertThat(settings.projects().checkThreads()).isEqualTo(Math.max(1, processors / 8)).isEqualTo(settings.projects().ruleThreads());
        assertThat(settings.engine().stepsForPerson()).isEqualTo(20);
        assertThat(settings.engine().cleaners()).isEqualTo(10);
        assertThat(settings.disagreements()).isEmpty();
        assertThat(settings.cache().commits()).isEqualTo((int) Math.max(16, 16 * gigabytes));
        assertThat(settings.comparisons().cacheStatements()).isEqualTo((int) Math.max(500_000, 250_000 * gigabytes));
        assertThat(CacheLimits.atLeast(8, 1_000_000)).isEqualTo(100_000);
        var small = TestSettings.with(Map.of("nmm.workflow-threads", "1"));
        assertThat(small.engine().stepsForPerson()).isEqualTo(1);
        assertThat(small.engine().cleaners()).isEqualTo(4);
        var own = TestSettings.with(Map.of("nmm.workflow-threads", "8", "nmm.engine.steps-for-person", "9", "nmm.engine.cleaners", "1"));
        assertThat(own.engine().cleaners()).isEqualTo(1);
        assertThat(own.disagreements()).singleElement().asString().contains("nmm.engine.steps-for-person", "nmm.workflow-threads");
    }

    // [utest->dsn~profile-types~5]
    @Test
    void theTypeOfAProfileHasACheck() throws IOException {
        for (var wrong : List.of("Schedule", "")) {
            var types = TestSettings.with(Map.of("nmm.profile-types.SM", wrong)).profileTypes();
            assertThatThrownBy(() -> TypeProposals.known("nmm.profile-types", types)).isInstanceOf(IllegalArgumentException.class)
                    .hasMessageStartingWith("The setting nmm.profile-types.SM has the value \"" + wrong + "\".").hasMessageContaining("market-time-unit");
        }
        // The variable NMM_PROFILE_TYPES_PS gives the name in lower case.
        var types = TestSettings.with(Map.of("nmm.profile-types.ps", "schedule")).profileTypes();
        assertThat(TypeProposals.known("nmm.profile-types", types).get("PS")).isEqualTo(ProfileType.SCHEDULE);
    }

    /** The supplied file writes "SM", and the variable gives "sm". The variable has the priority. */
    // [utest->dsn~profile-types~5]
    @Test
    void anEnvironmentVariableReplacesTheSuppliedTypeOfAProfile() {
        var environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("supplied", Map.of("nmm.profile-types.SM", "schedule", "nmm.profile-types.SC", "structural")));
        environment.getPropertySources().addFirst(new SystemEnvironmentPropertySource("variables-systemEnvironment", Map.of("NMM_PROFILE_TYPES_SM", "structural")));
        var types = Binder.get(environment).bindOrCreate("nmm", NmmSettings.class).profileTypes();
        assertThat(types).hasSize(2);
        assertThat(types.get("SM")).isEqualTo("structural");
    }

    // [utest->dsn~profile-types~5]
    @Test
    void theArchiveAgreesWithTheTypesOfTheProfiles() throws IOException {
        var supplied = TestSettings.supplied();
        assertThat(supplied.archive().structuralProfiles()).contains("EQ", "SC");
        assertThat(supplied.inputProfiles()).containsExactly("EQ", "SSH");
        assertThat(supplied.disagreements()).isEmpty();
        for (var other : List.of(Map.of("nmm.profile-types.OP", "schedule"), Map.of("nmm.profile-types.op", "schedule"), Map.of("nmm.result-profiles", "TP,OP"), Map.of("nmm.solution-profile", "OP"))) {
            var values = new HashMap<>(other);
            values.put("nmm.archive.structural-profiles", "EQ,OP");
            values.put("nmm.profile-types.EQ", "structural");
            assertThat(TestSettings.with(values).disagreements()).singleElement().asString().contains("nmm.archive.structural-profiles", "OP");
        }
    }
}
