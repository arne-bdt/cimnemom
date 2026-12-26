package io.github.arnebdt.cimnemom.nmm.register;

import io.github.arnebdt.cimnemom.data.Database;
import io.github.arnebdt.cimnemom.nmm.register.ExchangeLog.Entry;
import io.github.arnebdt.cimnemom.nmm.register.ExchangeLog.Result;
import io.github.arnebdt.cimnemom.nmm.register.ExchangeLog.Type;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
class ExchangeLogTest {

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");

    // [utest->dsn~exchange-log~2]
    @Test
    void theDatabaseKeepsTheEntries() {
        var one = new Entry(Instant.EPOCH, Type.IMPORT, Result.FAILED, "Zo\u00eb", null, List.of("urn:uuid:1", "\"{,}"), "line 1\nline 2");
        var two = new Entry(Instant.EPOCH, Type.EXPORT, Result.DONE, "Ada", UUID.randomUUID(), List.of(), null);
        var settings = new Database.Settings(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword(), 2);
        try (var database = Database.open(settings, "nmm").orElseThrow()) {
            new ExchangeLog.Postgres(database).add("Grid", one);
        }
        try (var database = Database.open(settings, "nmm").orElseThrow()) {
            var log = new ExchangeLog.Postgres(database);
            log.add("grid", two);
            log.add("other", two);
            assertThat(log.entries("GRID", 10)).containsExactly(two, one);
            assertThat(log.entries("grid", 1)).containsExactly(two);
        }
    }
}
