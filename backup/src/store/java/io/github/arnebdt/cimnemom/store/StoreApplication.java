package io.github.arnebdt.cimnemom.store;

import io.github.arnebdt.cimnemom.data.Database;
import io.github.arnebdt.cimnemom.settings.SettingsConfiguration;
import io.github.arnebdt.cimnemom.settings.WorkConfiguration;
import io.github.arnebdt.cimnemom.store.log.EventLogs;
import io.github.arnebdt.cimnemom.store.log.MemoryEventLogs;
import io.github.arnebdt.cimnemom.store.log.PostgresEventLogs;
import io.github.arnebdt.cimnemom.store.log.UnsavedContents;
import io.github.arnebdt.cimnemom.store.query.QueryLimits;
import io.github.arnebdt.cimnemom.store.query.QueryWatch;
import io.github.arnebdt.cimnemom.store.query.WatchedExecutor;
import io.github.arnebdt.cimnemom.version.GraphFiles;
import io.github.arnebdt.cimnemom.web.AccessFilter;
import io.github.arnebdt.cimnemom.store.query.CorrectOptimizer;
import io.github.arnebdt.cimnemom.store.query.Functions;
import io.github.arnebdt.cimnemom.web.AccessSettings;
import io.github.arnebdt.cimnemom.web.BodyLimits;
import io.github.arnebdt.cimnemom.web.RequestThreads;
import io.github.arnebdt.cimnemom.web.SecurityLogConfiguration;
import io.github.arnebdt.cimnemom.web.ServiceKey;
import io.github.arnebdt.cimnemom.web.Slots;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.binder.MeterBinder;
import jakarta.servlet.Filter;
import java.time.Clock;
import org.apache.jena.query.ARQ;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.Ordered;
import org.springframework.scheduling.annotation.EnableScheduling;

/** The store: a SPARQL server that keeps each version of its datasets. It knows nothing about CIM. */
@SpringBootApplication
@EnableScheduling
@Import({SecurityLogConfiguration.class, SettingsConfiguration.class, WorkConfiguration.class, RequestThreads.class})
@EnableConfigurationProperties({StoreSettings.class, AccessSettings.class})
public class StoreApplication {

    static {
        // A query or a SHACL rule must not send requests to other servers.
        // [impl->dsn~no-remote-access~1]
        ARQ.init();
        ARQ.globalServiceAllowed = false;
        Functions.restrict();
        CorrectOptimizer.install();
        WatchedExecutor.install();
    }

    /** The settings are in store.properties. Thus a test can start more than one service in one process. */
    public static SpringApplicationBuilder application() {
        return new SpringApplicationBuilder(StoreApplication.class).properties("spring.config.name=store");
    }

    public static void main(String[] args) {
        application().run(args);
    }

    @Bean
    EventLogs eventLogs(StoreSettings settings) {
        return Database.open(settings.database(), "store").<EventLogs>map(database -> new PostgresEventLogs(database, files(settings.files()), limits(settings)))
                .orElseGet(MemoryEventLogs::new);
    }

    /** The files for large graphs, or null if the operator did not select a directory. */
    // [impl->dsn~graph-files~3]
    private static GraphFiles files(StoreSettings.Files settings) {
        return settings.directory() == null ? null : new GraphFiles(settings.directory(), settings.limit().toBytes(), settings.graphs());
    }

    @Bean
    Datasets datasets(EventLogs logs, StoreSettings settings) {
        return new Datasets(logs, Clock.systemUTC(), settings);
    }

    // [impl->dsn~temporary-limits~1]
    private static UnsavedContents.Limits limits(StoreSettings settings) {
        return new UnsavedContents.Limits(settings.temporaryData().limit().toBytes(), settings.temporaryData().ownerTimeout(), settings.queryTimeout());
    }

    /** Spring closes this before the datasets and the database. Thus the store also gives signs while it saves the last imports. */
    // [impl->dsn~unsaved-contents~2]
    @Bean
    SignsOfLife signsOfLife(Datasets datasets, StoreSettings settings) {
        return new SignsOfLife(datasets, limits(settings));
    }

    // [impl->dsn~background-saving~2]
    @Bean
    SavesAtStop savesAtStop(Datasets datasets) {
        return new SavesAtStop(datasets);
    }

    // [impl->dsn~background-saving~2]
    @Bean
    MeterBinder unsavedCommits(Datasets datasets) {
        return registry -> {
            Gauge.builder("cimnemom.commits.unsaved", datasets, Datasets::unsaved).description("Commits that the database does not contain").register(registry);
            Gauge.builder("cimnemom.temporary.data", datasets, Datasets::temporarySize).baseUnit("bytes").description("The unsaved graphs of this server in the database").register(registry);
            Gauge.builder("cimnemom.commits.unsaved.age", datasets, Datasets::unsavedAge).baseUnit("seconds").description("The age of the oldest unsaved commit").register(registry);
        };
    }

    /** The sequence of the filters: first the address, then the key, and then the size. */
    @Bean
    FilterRegistrationBean<AccessFilter> accessFilter(AccessSettings settings) {
        return filter(new AccessFilter(settings), 10);
    }

    @Bean
    FilterRegistrationBean<ServiceKey.Filter> serviceKey(StoreSettings settings) {
        return filter(new ServiceKey.Filter(settings.clientSecret()), 11);
    }

    /** The store reads graphs and patches as a stream. */
    @Bean
    FilterRegistrationBean<BodyLimits> bodyLimits(AccessSettings settings) {
        return filter(new BodyLimits(settings, "/[^/]+/(update|version/revert)", "/[^/]+/(data|version/commits|version/copies)"), 12);
    }

    private static <T extends Filter> FilterRegistrationBean<T> filter(T filter, int position) {
        var registration = new FilterRegistrationBean<>(filter);
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + position);
        return registration;
    }

    /** The store does not know the users. Thus there is one limit for all of them together. */
    @Bean
    Slots slots(StoreSettings settings) {
        return new Slots(settings.maxQueries(), settings.queryTimeout());
    }

    // [impl->dsn~query-end~2]
    @Bean
    QueryWatch queryWatch(StoreSettings settings) {
        QueryLimits.configure(new QueryLimits(settings.maxTextSize().toBytes(), settings.maxDigits(), settings.maxRememberedSize().toBytes()));
        return new QueryWatch(settings.queryMemory().toBytes(), settings.memoryCheckInterval());
    }

    // [impl->dsn~health~2]
    @Bean
    HealthIndicator databaseHealthIndicator(EventLogs logs) {
        return () -> (logs.isReady() ? Health.up() : Health.down()).build();
    }
}
