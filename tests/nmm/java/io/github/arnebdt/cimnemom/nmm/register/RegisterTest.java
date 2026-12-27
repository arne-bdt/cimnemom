package io.github.arnebdt.cimnemom.nmm.register;

import io.github.arnebdt.cimnemom.data.Database.DatabaseException;
import io.github.arnebdt.cimnemom.data.Database;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class RegisterTest {

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");

    private static Register.Entry entry(String model, String version, ExchangeLog.Type type) {
        return new Register.Entry(model, "cgmes:model:EQ:north", UUID.randomUUID(), version, Instant.EPOCH, type, "<" + model + "> <urn:p> \"\u00eb\" .\n");
    }

    // [utest->dsn~model-register~3]
    @Test
    void theDatabaseKeepsEachModelOneTime() {
        var one = entry("urn:uuid:1", "1", ExchangeLog.Type.IMPORT);
        var two = entry("urn:uuid:2", "2", ExchangeLog.Type.EXPORT);
        var none = entry("urn:uuid:3", null, ExchangeLog.Type.IMPORT);
        var settings = new Database.Settings(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword(), 2, null);
        try (var database = Database.open(settings, "nmm").orElseThrow()) {
            new Register.Postgres(database).add("Grid", List.of(one, two, none));
        }
        try (var database = Database.open(settings, "nmm").orElseThrow()) {
            var register = new Register.Postgres(database);
            assertThat(register.graphs("GRID", List.of("cgmes:model:EQ:north", "urn:x"))).containsExactly(none, two, one);
            assertThat(register.models("grid", List.of("urn:uuid:1", "urn:uuid:9"))).containsOnlyKeys("urn:uuid:1").containsValue(one);
            assertThat(register.models("other", List.of("urn:uuid:1"))).isEmpty();
            // A known identifier keeps its first content.
            register.add("grid", List.of(entry("urn:uuid:1", "7", ExchangeLog.Type.IMPORT)));
            assertThat(register.models("grid", List.of("urn:uuid:1"))).containsValue(one);
            // Two servers cannot export the same version. But a partner can send a version that we used also.
            assertThatThrownBy(() -> register.add("grid", List.of(entry("urn:uuid:4", "2", ExchangeLog.Type.EXPORT))))
                    .isInstanceOfSatisfying(DatabaseException.class, e -> assertThat(e.isDuplicate()).isTrue());
            register.add("grid", List.of(entry("urn:uuid:5", "2", ExchangeLog.Type.IMPORT)));
            assertThat(register.models("grid", List.of("urn:uuid:4", "urn:uuid:5"))).containsOnlyKeys("urn:uuid:5");
        }
    }
}
