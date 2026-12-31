package io.github.arnebdt.cimnemom.nmm.validation;

import io.github.arnebdt.cimnemom.data.Database;
import io.github.arnebdt.cimnemom.nmm.model.RuleSets.Level;
import io.github.arnebdt.cimnemom.nmm.model.RuleSets.Severity;
import io.github.arnebdt.cimnemom.nmm.model.RuleSets.Trigger;
import io.github.arnebdt.cimnemom.nmm.validation.ValidationLog.Report;
import io.github.arnebdt.cimnemom.nmm.validation.ValidationLog.Rule;
import io.github.arnebdt.cimnemom.nmm.validation.ValidationLog.Status;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;

/** The database gives the same answers as the memory. */
@Testcontainers
class ValidationLogTest {

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");
    private static final UUID COMMIT = UUID.fromString("01970000-0000-7000-8000-0000000000aa");

    private static Database open() {
        return Database.open(Database.Settings.of(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword(), 2), "nmm").orElseThrow();
    }

    private static Report report(int id, Status status, String branch, String... mas) {
        return new Report(UUID.fromString("01970000-0000-7000-8000-%012d".formatted(id)), COMMIT, branch, "g", Trigger.MANUAL, status, List.of(mas), Instant.EPOCH, "ada", Instant.EPOCH,
                status.isDone() ? Instant.EPOCH : null, 1, 0, 0, null, List.of("cgmes:model:EQ:a"), List.of(), COMMIT, 0, 0,
                List.of(new Rule("s", null, Severity.VIOLATION, Level.VIOLATION, 1)), null);
    }

    // [utest->dsn~quality-gates~3]
    // [utest->dsn~validation-reports~3]
    @Test
    void findsTheNewestReport() {
        examine(new ValidationLog.Memory());
        try (var database = open()) {
            examine(new ValidationLog.Postgres(database));
        }
    }

    private static void examine(ValidationLog log) {
        var old = report(1, Status.CONFORMS, "main", "a", "b");
        var newest = report(2, Status.VIOLATIONS, "main", "b", "a");
        var running = report(3, Status.RUNNING, "main", "a", "b");
        var replaced = report(4, Status.REPLACED, "main", "a", "b");
        var other = report(5, Status.CONFORMS, "work", "a", "b");
        log.put("Grid", newest, "x", new byte[0]);
        log.put("Grid", old, "x", new byte[0]);
        log.put("Grid", running, "x", null);
        log.put("Grid", replaced, null, null);
        log.put("Grid", other, "y", new byte[0]);
        log.put("different", report(6, Status.CONFORMS, "main", "a", "b"), "x", new byte[0]);
        assertThat(log.newestByInput("GRID", List.of("x", "y", "z"))).containsOnlyKeys("x", "y").containsEntry("x", newest).containsEntry("y", other);
        assertThat(log.newestByInput("grid", List.of())).isEmpty();
        // The order of the authorities has no effect.
        var scope = ValidationLog.scope("g", "main", List.of("a", "b"), Instant.EPOCH);
        assertThat(log.newestByScope("grid", List.of(scope))).containsOnlyKeys(scope).containsEntry(scope, newest);
        assertThat(ValidationLog.scope("g", null, List.of("a"), Instant.EPOCH)).isNull();
        assertThat(log.open("grid")).containsExactly(new ValidationLog.Open(running, "x"));
        log.put("Grid", report(3, Status.FAILED, "main", "a", "b"), "x", null);
        assertThat(log.open("grid")).isEmpty();
        assertThat(log.newestByInput("grid", List.of("x")).get("x").status()).isEqualTo(Status.FAILED);
        // An update changes only a report that exists in the same dataset.
        log.put("Grid", running, "z", null);
        assertThat(log.update("other", report(3, Status.CONFORMS, "main", "a", "b"), "z", new byte[] {1})).isFalse();
        assertThat(log.open("grid")).containsExactly(new ValidationLog.Open(running, "z"));
        var end = report(3, Status.CONFORMS, "main", "a", "b");
        assertThat(log.update("GRID", end, "z", new byte[] {1})).isTrue();
        assertThat(log.get("grid", running.id())).contains(end);
        assertThat(log.results("grid", running.id())).contains(new byte[] {1});
        assertThat(log.newestByInput("grid", List.of("z"))).containsEntry("z", end);
        log.delete("grid");
        assertThat(log.update("grid", end, "z", null)).isFalse();
        assertThat(log.list("grid", null, 10)).isEmpty();
    }

    // [utest->dsn~validation-reports~3]
    @Test
    void readsAReportFromBefore() {
        var id = UUID.fromString("01970000-0000-7000-8000-000000000099");
        try (var database = open()) {
            database.<Integer>write(connection -> {
                try (var statement = connection.prepareStatement("INSERT INTO validation (id, dataset, commit, done, report) VALUES (?, 'older', ?, true, ?)")) {
                    statement.setObject(1, id);
                    statement.setObject(2, COMMIT);
                    statement.setString(3, "{\"id\":\"" + id + "\",\"commit\":\"" + COMMIT + "\",\"branch\":\"main\",\"ruleSet\":\"g\",\"trigger\":\"COMMIT\",\"status\":\"VIOLATIONS\",\"mas\":[\"a\"],"
                            + "\"scenarioTime\":null,\"author\":\"\",\"created\":\"2026-01-01T00:00:00Z\",\"finished\":\"2026-01-01T00:00:01Z\",\"violations\":1,\"warnings\":0,\"infos\":0,\"message\":null,"
                            + "\"data\":[],\"steps\":[{\"shapes\":\"s\",\"profiles\":[],\"graphs\":[],\"missing\":[],\"results\":1,\"message\":null,\"isError\":false}]}");
                    return statement.executeUpdate();
                }
            });
            var log = new ValidationLog.Postgres(database);
            var report = log.get("OLDER", id).orElseThrow();
            assertThat(report.rules()).isNull();
            assertThat(report.rulesCommit()).isNull();
            assertThat(report.changed()).isZero();
            assertThat(report.steps().getFirst().reason()).isNull();
            assertThat(log.newestByScope("older", List.of(ValidationLog.scope("g", "main", List.of("a"), null)))).isEmpty();
        }
    }
}
