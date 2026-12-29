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

    // [utest->dsn~exchange-log~4]
    @Test
    void theDatabaseKeepsTheEntries() {
        var one = new Entry(1, Instant.EPOCH, Type.IMPORT, Result.FAILED, "Zo\u00eb", null, List.of("urn:uuid:1", "\"{,}"), "line 1\nline 2", null);
        var two = new Entry(2, Instant.EPOCH, Type.EXPORT, Result.DONE, "Ada", UUID.randomUUID(), List.of("m1", "m2"), null, "Centre");
        var three = new Entry(4, Instant.EPOCH, Type.EXPORT, Result.DONE, "Ada", null, List.of("m3"), null, "Centre");
        var failed = new Entry(5, Instant.EPOCH, Type.EXPORT, Result.FAILED, "Ada", null, List.of("m4"), "x", "Centre");
        var settings = new Database.Settings(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword(), 2, null);
        try (var database = Database.open(settings, "nmm").orElseThrow()) {
            new ExchangeLog.Postgres(database).add("Grid", one);
        }
        try (var database = Database.open(settings, "nmm").orElseThrow()) {
            var log = new ExchangeLog.Postgres(database);
            log.add("grid", two);
            assertThat(log.find("Grid", 2)).contains(two);
            assertThat(log.find("other", 2)).isEmpty();
            assertThat(log.entries("GRID", 10)).containsExactly(two, one);
            assertThat(log.entries("grid", 1)).containsExactly(two);
            for (var each : List.of(log, new ExchangeLog.Memory())) {
                List.of(one, two, three, failed).forEach(entry -> each.add("sent", entry));
                // The first export with this name comes after two other entries.
                long first = each.entries("sent", 10).get(2).id();
                assertThat(each.sent("sent", "Centre", List.of("m1", "m3"), first)).containsExactly("m1");
                assertThat(each.find("SENT", first).orElseThrow().models()).containsExactly("m1", "m2");
                assertThat(each.sent("Sent", "Centre", List.of("m1", "m3", "m4", "urn:uuid:1"), Long.MAX_VALUE)).containsExactly("m3", "m1");
                assertThat(each.sent("sent", "other", List.of("m1"), Long.MAX_VALUE)).isEmpty();
                // The deletion of a dataset keeps the entries of the others.
                each.add("kept", one);
                each.delete("SENT");
                assertThat(each.entries("sent", 10)).isEmpty();
                assertThat(each.entries("kept", 10)).hasSize(1);
            }
        }
    }
}
