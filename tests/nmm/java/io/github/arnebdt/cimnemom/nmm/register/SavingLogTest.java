package io.github.arnebdt.cimnemom.nmm.register;

import io.github.arnebdt.cimnemom.data.Database;
import io.github.arnebdt.cimnemom.nmm.register.ExchangeLog.Result;
import io.github.arnebdt.cimnemom.nmm.register.SavingLog.Saving;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;

/** The two forms of the log have the same behavior. */
@Testcontainers
class SavingLogTest {

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");

    private record Logs(ExchangeLog log, Register register, SavingLog saving) {
    }

    private static void inEach(Consumer<Logs> test) {
        var log = new ExchangeLog.Memory();
        var register = new Register.Memory();
        test.accept(new Logs(log, register, new SavingLog.Memory(log, register)));
        var settings = new Database.Settings(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword(), 2, null);
        try (var database = Database.open(settings, "nmm").orElseThrow()) {
            test.accept(new Logs(new ExchangeLog.Postgres(database), new Register.Postgres(database), new SavingLog.Postgres(database)));
        }
    }

    private static Saving start(Logs logs, String dataset, String model) {
        var saving = new Saving(dataset, "main", UUID.randomUUID(), UUID.randomUUID(), "Zo\u00eb", "Number of models: 1.");
        logs.saving().start(saving, List.of(model), List.of(new Register.Entry(model, "cgmes:model:EQ:a", saving.commit(), "1", Instant.EPOCH, ExchangeLog.Type.IMPORT, "")));
        return saving;
    }

    // [utest->dsn~import-saving~1]
    // [utest->dsn~exchange-log~4]
    @Test
    void theRowAndTheEntriesChangeTogether() {
        inEach(logs -> {
            var done = start(logs, "Grid", "m1");
            var lost = start(logs, "Grid", "m2");
            var cancelled = start(logs, "Grid", "m3");
            // After a restart, the service needs all members.
            assertThat(logs.saving().open()).containsExactly(done, lost, cancelled);
            assertThat(logs.log().entries("grid", 10)).extracting(ExchangeLog.Entry::result).containsOnly(Result.SAVING);
            assertThat(logs.register().models("grid", List.of("m1", "m2", "m3"))).hasSize(3);

            assertThat(logs.saving().end(done, null)).isTrue();
            assertThat(logs.saving().end(lost, "It is lost.")).isTrue();
            logs.saving().cancel(cancelled);
            assertThat(logs.saving().open()).isEmpty();
            assertThat(logs.register().models("grid", List.of("m1", "m2", "m3"))).containsOnlyKeys("m1");
            assertThat(logs.log().entries("grid", 10)).extracting(ExchangeLog.Entry::result).containsExactly(Result.FAILED, Result.DONE);
            assertThat(logs.saving().find("GRID", lost.commit()).orElseThrow().detail()).isEqualTo("It is lost.");
            assertThat(logs.saving().find("grid", cancelled.commit())).isEmpty();
            assertThat(logs.saving().find("other", done.commit())).isEmpty();
        });
    }

    /** The first answer of the database can be lost. */
    // [utest->dsn~import-saving~1]
    @Test
    void aRepetitionGivesTheSameAnswer() {
        inEach(logs -> {
            var done = start(logs, "again", "m1");
            assertThat(logs.saving().end(done, null)).isTrue();
            assertThat(logs.saving().end(done, null)).isTrue();
            assertThat(logs.saving().end(done, "Too late.")).isFalse();
            logs.saving().cancel(done);
            assertThat(logs.saving().find("again", done.commit()).orElseThrow().result()).isEqualTo(Result.DONE);
            assertThat(logs.register().models("again", List.of("m1"))).hasSize(1);
        });
    }

    // [utest->dsn~import-saving~1]
    @Test
    void aDeletedDatasetStaysEmpty() {
        inEach(logs -> {
            var old = start(logs, "gone", "m1");
            logs.log().delete("gone");
            logs.register().delete("gone");
            // Somebody makes the dataset again, and imports the same model.
            var next = start(logs, "gone", "m1");
            assertThat(logs.saving().end(old, "It is lost.")).isFalse();
            assertThat(logs.register().models("gone", List.of("m1")).get("m1").revision()).isEqualTo(next.commit());
            assertThat(logs.log().entries("gone", 10)).hasSize(1);
        });
    }
}
