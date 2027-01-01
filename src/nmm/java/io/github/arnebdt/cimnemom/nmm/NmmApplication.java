package io.github.arnebdt.cimnemom.nmm;

import io.github.arnebdt.cimnemom.data.Database;
import io.github.arnebdt.cimnemom.nmm.access.AutomaticMerges;
import io.github.arnebdt.cimnemom.nmm.access.DatasetSources;
import io.github.arnebdt.cimnemom.nmm.access.GrantLog;
import io.github.arnebdt.cimnemom.nmm.access.LoginSettings;
import io.github.arnebdt.cimnemom.nmm.access.OfficialDatasets;
import io.github.arnebdt.cimnemom.nmm.access.SecurityEvents;
import io.github.arnebdt.cimnemom.nmm.change.ChangeSetLog;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.config.PageLimits;
import io.github.arnebdt.cimnemom.nmm.delivery.DeliveryArchives;
import io.github.arnebdt.cimnemom.nmm.exchange.FileReading;
import io.github.arnebdt.cimnemom.nmm.exchange.ImportSequence;
import io.github.arnebdt.cimnemom.nmm.model.Schemas;
import io.github.arnebdt.cimnemom.nmm.project.ProjectLog;
import io.github.arnebdt.cimnemom.nmm.register.ExchangeLog;
import io.github.arnebdt.cimnemom.nmm.register.Register;
import io.github.arnebdt.cimnemom.nmm.register.SavingLog;
import io.github.arnebdt.cimnemom.nmm.settings.SettingsStore;
import io.github.arnebdt.cimnemom.nmm.validation.ValidationLog;
import io.github.arnebdt.cimnemom.nmm.workflow.WorkflowEngine;
import io.github.arnebdt.cimnemom.settings.SettingsConfiguration;
import io.github.arnebdt.cimnemom.settings.WorkConfiguration;
import io.github.arnebdt.cimnemom.web.AccessFilter;
import io.github.arnebdt.cimnemom.web.AccessSettings;
import io.github.arnebdt.cimnemom.web.BodyLimits;
import io.github.arnebdt.cimnemom.web.RequestThreads;
import io.github.arnebdt.cimnemom.web.SecurityLogConfiguration;
import io.github.arnebdt.cimnemom.nmm.workflow.Runs;
import io.micrometer.core.instrument.MeterRegistry;
import java.io.IOException;
import java.time.InstantSource;
import java.util.Optional;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.Ordered;

/** The NMM service: CIM models, their headers and their files, on top of the store. */
@SpringBootApplication
@Import({SecurityLogConfiguration.class, SettingsConfiguration.class, WorkConfiguration.class, RequestThreads.class})
@EnableConfigurationProperties({NmmSettings.class, AccessSettings.class, LoginSettings.class, PageLimits.class})
public class NmmApplication {

    /** The database of this service, if there is one. */
    record Storage(Optional<Database> database) implements DisposableBean {
        @Override
        public void destroy() {
            database.ifPresent(Database::close);
        }
    }

    /** The settings are in nmm.properties. */
    public static SpringApplicationBuilder application() {
        return new SpringApplicationBuilder(NmmApplication.class).properties("spring.config.name=nmm");
    }

    public static void main(String[] args) {
        application().run(args);
    }

    @Bean
    Storage storage(NmmSettings settings) {
        return new Storage(Database.open(settings.database(), "nmm"));
    }

    @Bean
    ExchangeLog exchangeLog(Storage storage) {
        return storage.database().<ExchangeLog>map(ExchangeLog.Postgres::new).orElseGet(ExchangeLog.Memory::new);
    }

    @Bean
    Register register(Storage storage) {
        return storage.database().<Register>map(Register.Postgres::new).orElseGet(Register.Memory::new);
    }

    // [impl->dsn~import-saving~3]
    @Bean
    SavingLog savingLog(Storage storage, ExchangeLog log, Register register) {
        return storage.database().<SavingLog>map(SavingLog.Postgres::new).orElseGet(() -> new SavingLog.Memory((ExchangeLog.Memory) log, (Register.Memory) register));
    }

    /** Spring closes it at the end of the process. */
    @Bean
    FileReading fileReading(NmmSettings settings) {
        return new FileReading(settings.parallelImports(), settings.maxImports(), settings.importMemory().toBytes(), settings.importLargestFile().toBytes(), settings.importThreads(),
                settings.maxImportFiles(), settings.importWait());
    }

    @Bean
    ImportSequence importSequence(NmmSettings settings) {
        return new ImportSequence(settings.importSequenceWait(), settings.importSequenceKept(), InstantSource.system());
    }

    @Bean
    ValidationLog validationLog(Storage storage) {
        return storage.database().<ValidationLog>map(ValidationLog.Postgres::new).orElseGet(ValidationLog.Memory::new);
    }

    @Bean
    GrantLog grantLog(Storage storage, LoginSettings login) {
        if (login.isEnabled() && storage.database().isEmpty()) {
            LoggerFactory.getLogger(NmmApplication.class).warn("The service has no database. At the end of the process, it forgets all permissions.");
        }
        return storage.database().<GrantLog>map(GrantLog.Postgres::new).orElseGet(GrantLog.Memory::new);
    }

    @Bean
    SettingsStore settingsStore(Storage storage) {
        return storage.database().<SettingsStore>map(SettingsStore.Postgres::new).orElseGet(SettingsStore.Memory::new);
    }

    @Bean
    DatasetSources datasetSources(Storage storage) {
        return storage.database().<DatasetSources>map(DatasetSources.Postgres::new).orElseGet(DatasetSources.Memory::new);
    }

    @Bean
    OfficialDatasets officialDatasets(Storage storage) {
        return storage.database().<OfficialDatasets>map(OfficialDatasets.Postgres::new).orElseGet(OfficialDatasets.Memory::new);
    }

    @Bean
    AutomaticMerges automaticMerges(Storage storage) {
        return storage.database().<AutomaticMerges>map(AutomaticMerges.Postgres::new).orElseGet(AutomaticMerges.Memory::new);
    }

    @Bean
    ChangeSetLog changeSetLog(Storage storage) {
        return storage.database().<ChangeSetLog>map(ChangeSetLog.Postgres::new).orElseGet(ChangeSetLog.Memory::new);
    }

    @Bean
    ProjectLog projectLog(Storage storage) {
        return storage.database().<ProjectLog>map(ProjectLog.Postgres::new).orElseGet(ProjectLog.Memory::new);
    }

    @Bean
    Runs workflowRuns(Storage storage, NmmSettings settings) {
        return new Runs(storage.database().orElse(null), WorkflowEngine.limitsOf(settings.engine()));
    }

    /** Spring closes it at the end of the process. */
    @Bean
    DeliveryArchives deliveryArchives(Storage storage, NmmSettings settings, MeterRegistry meters) {
        return new DeliveryArchives(storage.database().orElse(null), settings.archive(), meters);
    }

    /** The schemas for new datasets. */
    @Bean
    Schemas newSchemas(NmmSettings settings) throws IOException {
        return settings.schemasDirectory() == null ? Schemas.EMPTY : Schemas.read(settings.schemasDirectory());
    }

    @Bean
    FilterRegistrationBean<AccessFilter> accessFilter(AccessSettings settings) {
        var filter = new FilterRegistrationBean<>(new AccessFilter(settings));
        // It must reject a request before the login reads it.
        filter.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        return filter;
    }

    /** It must operate before the login, because the login can read a form. */
    @Bean
    FilterRegistrationBean<BodyLimits> bodyLimits(AccessSettings settings) {
        // Each of the large requests needs the right EDIT, CONFIGURE or RULES. The import limit applies to them.
        var filter = new FilterRegistrationBean<>(new BodyLimits(settings, "/[^/]+/(update|version/revert|projects/[^/]+/update|rule-sets|names/[^/]+|profiles|schemas)",
                "/[^/]+/(cimxml|data|version/commits)|/delivery-archives/[^/]+/runs(/[^/]+/files)?"));
        filter.setOrder(Ordered.HIGHEST_PRECEDENCE + 15);
        return filter;
    }

    @Bean
    FilterRegistrationBean<SecurityEvents> securityEvents() {
        var filter = new FilterRegistrationBean<>(new SecurityEvents());
        // It must also see the requests that the other filters reject.
        filter.setOrder(Ordered.HIGHEST_PRECEDENCE + 5);
        return filter;
    }

    // [impl->dsn~health~2]
    @Bean
    HealthIndicator databaseHealthIndicator(Storage storage) {
        return () -> (storage.database().map(Database::isReady).orElse(true) ? Health.up() : Health.down()).build();
    }
}
