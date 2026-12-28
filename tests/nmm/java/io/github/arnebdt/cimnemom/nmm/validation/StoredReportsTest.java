package io.github.arnebdt.cimnemom.nmm.validation;

import io.github.arnebdt.cimnemom.data.Database;
import io.github.arnebdt.cimnemom.nmm.model.RuleSets.Trigger;
import io.github.arnebdt.cimnemom.nmm.validation.ValidationLog.Report;
import io.github.arnebdt.cimnemom.nmm.validation.ValidationLog.Status;
import io.github.arnebdt.cimnemom.nmm.validation.ValidationLog.Step;
import io.github.arnebdt.cimnemom.version.Uuid7;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;

/** The database gives the same answers as the memory, and it keeps them. */
@Testcontainers
class StoredReportsTest {

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");
    private static final Instant TIME = Instant.parse("2026-01-01T00:30:00.123Z");
    private static final UUID FIRST = UUID.randomUUID();
    private static final UUID SECOND = UUID.randomUUID();

    private static Database database() {
        return Database.open(new Database.Settings(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword(), 2, null), "nmm").orElseThrow();
    }

    /** @param second gives the sequence of the reports */
    private static Report report(int second, UUID commit, Status status) {
        return new Report(Uuid7.create(TIME.plusSeconds(second)), commit, "main", "rules", Trigger.COMMIT, status, List.of("http://example.org/north"), TIME, "Zo\u00eb", TIME, null,
                0, 0, 0, null, List.of(), List.of(), commit, 0, 0, null, null);
    }

    // [utest->dsn~validation-reports~2]
    // [utest->dsn~validation-queue~1]
    @Test
    void theDatabaseKeepsTheReports() {
        var one = report(1, FIRST, Status.QUEUED);
        var two = report(2, FIRST, Status.RUNNING);
        var three = report(3, SECOND, Status.QUEUED);
        var other = report(4, FIRST, Status.QUEUED);
        // The second write replaces the first one, and it supplies the results.
        var done = new Report(one.id(), FIRST, "main", "rules", Trigger.COMMIT, Status.VIOLATIONS, one.mas(), TIME, "Zo\u00eb", TIME, TIME.plusSeconds(9), 1, 2, 3, "a message",
                List.of("cgmes:model:EQ:north"), List.of(new Step("SSH456", List.of("SSH"), List.of("cgmes:model:SSH"), List.of("EQ"), 6, null, false, null), new Step("x", List.of(), List.of(), List.of(), null, "absent", true, null)),
                SECOND, 4, 5, null, null);
        var results = new byte[] {0, 1, -1};
        write(new ValidationLog.Memory(), one, two, three, other, done, results);
        try (var database = database()) {
            write(new ValidationLog.Postgres(database), one, two, three, other, done, results);
        }
        // The service starts again.
        try (var database = database()) {
            var log = new ValidationLog.Postgres(database);
            examine(log, one, two, three, other, done, results);
            log.delete("GRID", List.of(FIRST, UUID.randomUUID()));
            assertThat(log.list("grid", null, 10)).containsExactly(three);
            assertThat(log.get("grid", done.id())).isEmpty();
            assertThat(log.results("grid", done.id())).isEmpty();
            assertThat(log.list("other", null, 10)).containsExactly(other);
            log.delete("Other");
            assertThat(log.list("other", null, 10)).isEmpty();
            assertThat(log.list("grid", null, 10)).hasSize(1);
        }
    }

    private static void write(ValidationLog log, Report one, Report two, Report three, Report other, Report done, byte[] results) {
        List.of(one, two, three).forEach(report -> log.put("Grid", report, null, null));
        log.put("Other", other, null, null);
        log.put("GRID", done, "input", results);
        examine(log, one, two, three, other, done, results);
    }

    private static void examine(ValidationLog log, Report one, Report two, Report three, Report other, Report done, byte[] results) {
        assertThat(log.get("grid", one.id())).contains(done);
        assertThat(log.get("other", one.id())).isEmpty();
        assertThat(log.results("Grid", done.id()).orElseThrow()).isEqualTo(results);
        assertThat(log.results("Grid", two.id())).isEmpty();
        assertThat(log.results("other", done.id())).isEmpty();
        assertThat(log.list("GRID", null, 10)).containsExactly(three, two, done);
        assertThat(log.list("grid", null, 2)).containsExactly(three, two);
        assertThat(log.list("grid", FIRST, 10)).containsExactly(two, done);
        // The oldest validation continues first.
        assertThat(log.open()).isEqualTo(Map.of("grid", List.of(two, three), "other", List.of(other)));
    }

    // [utest->dsn~validation-reports~2]
    @Test
    void aMessageCanContainEachCharacter() {
        try (var database = database()) {
            var log = new ValidationLog.Postgres(database);
            // PostgreSQL cannot store the character with the code 0. The second message only shows its name, for example in an incorrect pattern.
            for (var message : List.of("a\0b", "The pattern \\u0000 is not correct", "\\\0\\", "\"\n\u00eb\ud83d\ude00")) {
                var report = report(5, FIRST, Status.QUEUED).with(Status.FAILED, message, TIME);
                log.put("text", report, null, null);
                assertThat(log.get("text", report.id()).orElseThrow().message()).isEqualTo(message.replace("\0", ""));
            }
            assertThat(log.list("text", null, 10)).hasSize(4);
        }
    }
}
