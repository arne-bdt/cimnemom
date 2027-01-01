package io.github.arnebdt.cimnemom.core.server;

import com.zaxxer.hikari.HikariDataSource;
import io.github.arnebdt.cimnemom.core.api.GridRef;
import io.github.arnebdt.cimnemom.core.exchange.Importer;
import io.github.arnebdt.cimnemom.core.grid.GridSystem;
import java.nio.file.Path;
import java.util.Map;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.JacksonModule;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.ValueSerializer;
import tools.jackson.databind.module.SimpleModule;

/** The one process with the core and the components. */
@SpringBootApplication
@EnableConfigurationProperties(Options.class)
class Program {

    /** Nobody must change these values, thus they are not in settings.properties. */
    private static final Map<String, Object> FIXED = Map.of(
            "spring.config.name", "settings",
            "spring.main.banner-mode", "off",
            "server.shutdown", "immediate",
            "spring.servlet.multipart.enabled", "false",
            "spring.web.resources.static-locations", "classpath:/pages/",
            "spring.jackson.deserialization.fail-on-unknown-properties", "true",
            "spring.jackson.mapper.accept-case-insensitive-enums", "true",
            "spring.jackson.datatype.enum.write-enums-to-lowercase", "true");

    public static void main(String[] args) {
        start(args);
    }

    static ConfigurableApplicationContext start(String... args) {
        var program = new SpringApplication(Program.class);
        program.setDefaultProperties(FIXED);
        return program.run(args);
    }

    @Bean(destroyMethod = "close")
    HikariDataSource database(Options options) {
        var source = new HikariDataSource();
        source.setJdbcUrl(options.database().url());
        source.setUsername(options.database().user());
        source.setPassword(options.database().password());
        // Each thread of the store needs one. The requests share the others, and wait if there are not sufficient.
        source.setMaximumPoolSize(options.usedThreads() + 20);
        source.setMinimumIdle(2);
        return source;
    }

    /** At this time, each person who is logged in can read and change each study. Part B of the trial adds the permissions. */
    @Bean(destroyMethod = "close")
    GridSystem gridSystem(HikariDataSource database, Options options) {
        return new GridSystem(database, Path.of(options.folder()), options.settings(), (who, right, part) -> true);
    }

    @Bean
    Importer importer(GridSystem system) {
        return new Importer(system);
    }

    /** The address of a grid is a text. */
    @Bean
    JacksonModule gridRefs() {
        return new SimpleModule().addSerializer(GridRef.class, new ValueSerializer<GridRef>() {
            @Override
            public void serialize(GridRef ref, JsonGenerator json, SerializationContext context) {
                json.writeString(ref.text());
            }
        }).addDeserializer(GridRef.class, new ValueDeserializer<GridRef>() {
            @Override
            public GridRef deserialize(JsonParser json, DeserializationContext context) {
                return new GridRef(json.getValueAsString());
            }
        });
    }
}
