package io.github.arnebdt.cimnemom.nmm.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.arnebdt.cimnemom.data.Database;
import java.sql.DriverManager;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

/** Runs from before the change of the name "scenario" to "study". */
// [utest->dsn~study-names~1]
@Testcontainers
class OldRunsTest {

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");

    /** @param values the values for the copy as SQL */
    private static String run(String dataset, String values) {
        return "INSERT INTO nmm.workflow_run (public_id, dataset, branch, source, name, definition, definition_commit, person, inputs, scenario, status, deadline) VALUES (gen_random_uuid(), '"
                + dataset + "', 'main', 'grid', 'w', '{\"appliesTo\":\"SCENARIO\"}', gen_random_uuid(), '{\"name\":\"mona\"}', '{}', " + values + ", 'QUEUED', now())";
    }

    @Test
    void theValuesForTheCopyGetTheNewName() throws Exception {
        Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()).schemas("nmm").createSchemas(true)
                .locations("classpath:db/nmm").target("15").load().migrate();
        try (var connection = DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()); var statement = connection.createStatement()) {
            statement.execute(run("tomorrow", "'{\"scenario\":{\"name\":\"tomorrow\",\"start\":\"2026-01-01T00:00:00Z\",\"end\":\"2026-01-02T00:00:00Z\",\"mas\":[\"scenario\"],\"omit\":null},"
                    + "\"commit\":\"01a2aa12-4837-7883-adf1-3bdf5c63ee8d\",\"asOf\":null,\"author\":\"mona\",\"message\":\"Make a scenario from grid\"}'"));
            statement.execute(run("grid", "NULL"));
        }
        try (var database = Database.open(Database.Settings.of(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword(), 2), "nmm").orElseThrow()) {
            database.read(connection -> {
                try (var rows = connection.createStatement().executeQuery("SELECT study::text FROM workflow_run ORDER BY id")) {
                    rows.next();
                    var values = JsonMapper.shared().readValue(rows.getString(1), CopyTask.Values.class);
                    assertThat(values.study().name()).isEqualTo("tomorrow");
                    assertThat(values.study().mas()).containsExactly("scenario");
                    assertThat(values.commit()).hasToString("01a2aa12-4837-7883-adf1-3bdf5c63ee8d");
                    assertThat(values.message()).isEqualTo("Make a scenario from grid");
                    rows.next();
                    assertThat(rows.getString(1)).isNull();
                    return null;
                }
            });
        }
    }
}
