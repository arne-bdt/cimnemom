package io.github.arnebdt.cimnemom.store;

import io.github.arnebdt.cimnemom.data.Database;
import io.github.arnebdt.cimnemom.store.log.EventLogs;
import io.github.arnebdt.cimnemom.store.log.MemoryEventLogs;
import io.github.arnebdt.cimnemom.store.log.PostgresEventLogs;
import io.github.arnebdt.cimnemom.web.AccessFilter;
import io.github.arnebdt.cimnemom.web.AccessSettings;
import io.github.arnebdt.cimnemom.store.query.UnionGraphs;
import java.time.Clock;
import org.apache.jena.query.ARQ;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;

/** The store: a SPARQL server that keeps each version of its datasets. It knows nothing about CIM. */
@SpringBootApplication
@EnableScheduling
@EnableConfigurationProperties({StoreSettings.class, AccessSettings.class})
public class StoreApplication {

    static {
        // A query or a SHACL rule must not send requests to other servers.
        // [impl->dsn~no-remote-access~1]
        ARQ.init();
        ARQ.globalServiceAllowed = false;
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
        return Database.open(settings.database(), "store").<EventLogs>map(PostgresEventLogs::new).orElseGet(MemoryEventLogs::new);
    }

    @Bean
    Datasets datasets(EventLogs logs) {
        return new Datasets(logs, Clock.systemUTC());
    }

    @Bean
    UnionGraphs unionGraphs(StoreSettings settings) {
        return new UnionGraphs(settings.unionGraphs());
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
