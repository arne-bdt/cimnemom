package io.github.arnebdt.cimnemom.nmm.register;

import io.github.arnebdt.cimnemom.data.Database.DatabaseException;
import io.github.arnebdt.cimnemom.data.Database;
import java.sql.SQLException;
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

    // [utest->dsn~delete-steps~1]
    @Test
    void aDeletionKeepsTheModelsOfOtherCommitsAndDatasets() {
        var settings = new Database.Settings(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword(), 2, null);
        try (var database = Database.open(settings, "nmm").orElseThrow()) {
            for (var register : List.of(new Register.Memory(), new Register.Postgres(database))) {
                var models = List.of("urn:uuid:a", "urn:uuid:b", "urn:uuid:c");
                var all = List.of(entry("urn:uuid:a", "1", ExchangeLog.Type.IMPORT), entry("urn:uuid:b", "2", ExchangeLog.Type.EXPORT), entry("urn:uuid:c", "3", ExchangeLog.Type.IMPORT));
                register.add("First", all);
                register.add("second", all);
                register.delete("FIRST", List.of(all.get(0).revision(), all.get(1).revision(), UUID.randomUUID()));
                assertThat(register.models("first", models)).containsOnlyKeys("urn:uuid:c");
                assertThat(register.models("second", models)).hasSize(3);
                register.delete("first", List.of());
                assertThat(register.models("first", models)).hasSize(1);
                // The version of a deleted export is free again.
                register.add("first", List.of(entry("urn:uuid:d", "2", ExchangeLog.Type.EXPORT)));
                register.delete("Second");
                assertThat(register.models("second", models)).isEmpty();
                assertThat(register.models("first", List.of("urn:uuid:c", "urn:uuid:d"))).hasSize(2);
            }
        }
    }

    // [utest->dsn~newer-tables~1]
    @Test
    void anOldVersionDoesNotUseTheTablesOfANewVersion() {
        var settings = new Database.Settings(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword(), 2, null);
        // The other test uses the same database, thus this one uses the tables of a different service.
        try (var database = Database.open(settings, "future").orElseThrow()) {
            database.<Integer>write(connection -> connection.createStatement().executeUpdate("INSERT INTO future.flyway_schema_history SELECT 2, '2', 'newer', 'SQL', 'V2__newer.sql', 1, installed_by, now(), 1, true FROM future.flyway_schema_history WHERE version = '1'"));
        }
        assertThatThrownBy(() -> Database.open(settings, "future")).isInstanceOf(IllegalStateException.class).hasMessageContaining("(version 2)").hasMessageContaining("restore a backup");
        try (var connection = POSTGRES.createConnection("")) {
            connection.createStatement().executeUpdate("DELETE FROM future.flyway_schema_history WHERE version = '2'");
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
        try (var database = Database.open(settings, "future").orElseThrow()) {
            assertThat(database.isReady()).isTrue();
        }
    }
}
