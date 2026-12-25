package io.github.arnebdt.cimnemom.nmm;

import io.github.arnebdt.cimnemom.data.Database;
import io.github.arnebdt.cimnemom.web.AccessFilter;
import io.github.arnebdt.cimnemom.web.AccessSettings;
import java.io.IOException;
import java.util.Optional;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.context.annotation.Bean;

/** The NMM service: CIM models, their headers and their files, on top of the store. */
@SpringBootApplication
@EnableConfigurationProperties({NmmSettings.class, AccessSettings.class})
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

    @Bean
    ValidationLog validationLog(Storage storage) {
        return storage.database().<ValidationLog>map(ValidationLog.Postgres::new).orElseGet(ValidationLog.Memory::new);
    }

    /** The schemas for new datasets. */
    @Bean
    Schemas newSchemas(NmmSettings settings) throws IOException {
        return settings.schemasDirectory() == null ? Schemas.EMPTY : Schemas.read(settings.schemasDirectory());
    }

    @Bean
    AccessFilter accessFilter(AccessSettings settings) {
        return new AccessFilter(settings);
    }

    // [impl->dsn~health~1]
    @Bean
    HealthIndicator databaseHealthIndicator(Storage storage) {
        return () -> (storage.database().map(Database::isReady).orElse(true) ? Health.up() : Health.down()).build();
    }
}
