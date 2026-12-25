package io.github.arnebdt.cimnemom.store;

import io.github.arnebdt.cimnemom.data.Database;
import io.github.arnebdt.cimnemom.store.log.EventLogs;
import io.github.arnebdt.cimnemom.store.log.MemoryEventLogs;
import io.github.arnebdt.cimnemom.store.log.PostgresEventLogs;
import io.github.arnebdt.cimnemom.version.GraphFiles;
import io.github.arnebdt.cimnemom.web.AccessFilter;
import io.github.arnebdt.cimnemom.store.query.Functions;
import io.github.arnebdt.cimnemom.web.AccessSettings;
import io.github.arnebdt.cimnemom.web.SecurityLogConfiguration;
import java.time.Clock;
import org.apache.jena.query.ARQ;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.annotation.EnableScheduling;

/** The store: a SPARQL server that keeps each version of its datasets. It knows nothing about CIM. */
@SpringBootApplication
@EnableScheduling
@Import(SecurityLogConfiguration.class)
@EnableConfigurationProperties({StoreSettings.class, AccessSettings.class})
public class StoreApplication {

    static {
        // A query or a SHACL rule must not send requests to other servers.
        // [impl->dsn~no-remote-access~1]
        ARQ.init();
        ARQ.globalServiceAllowed = false;
        Functions.restrict();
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
        return Database.open(settings.database(), "store").<EventLogs>map(database -> new PostgresEventLogs(database, files(settings.files())))
                .orElseGet(MemoryEventLogs::new);
    }

    /** The files for large graphs, or null if the operator did not select a directory. */
    // [impl->dsn~graph-files~1]
    private static GraphFiles files(StoreSettings.Files settings) {
        return settings.directory() == null ? null : new GraphFiles(settings.directory(), settings.limit().toBytes(), settings.graphs());
    }

    @Bean
    Datasets datasets(EventLogs logs, StoreSettings settings) {
        return new Datasets(logs, Clock.systemUTC(), settings);
    }

    @Bean
    AccessFilter accessFilter(AccessSettings settings) {
        return new AccessFilter(settings);
    }

    // [impl->dsn~health~1]
    @Bean
    HealthIndicator databaseHealthIndicator(EventLogs logs) {
        return () -> (logs.isReady() ? Health.up() : Health.down()).build();
    }
}
