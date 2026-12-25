package io.github.arnebdt.cimnemom.nmm;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.arnebdt.cimnemom.data.Database;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** The database gives the same answers as the memory, and it keeps them. */
@Testcontainers
class PermissionTablesTest {

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");

    private static Database open() {
        return Database.open(new Database.Settings(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword(), 2), "nmm").orElseThrow();
    }

    // [utest->dsn~dataset-permissions~1]
    @Test
    void keepsTheSourceOfADataset() {
        change(new DatasetSources.Memory());
        try (var database = open()) {
            change(new DatasetSources.Postgres(database));
        }
        try (var database = open()) {
            examine(new DatasetSources.Postgres(database));
        }
    }

    private static void change(DatasetSources sources) {
        sources.put("Study", "old");
        sources.put("STUDY", "Grid");
        sources.add("study", "different");
        sources.add("late", "Grid");
        sources.put("gone", "Grid");
        sources.delete("GONE");
        examine(sources);
    }

    private static void examine(DatasetSources sources) {
        assertThat(sources.get("sTudy")).contains("grid");
        assertThat(sources.get("LATE")).contains("grid");
        assertThat(sources.get("gone")).isEmpty();
    }

    // [utest->dsn~own-approval~1]
    @Test
    void keepsTheAutomaticMerges() {
        var id = UUID.randomUUID();
        try (var database = open()) {
            var merges = new AutomaticMerges.Postgres(database);
            merges.add(id);
            merges.add(id);
        }
        try (var database = open()) {
            var merges = new AutomaticMerges.Postgres(database);
            assertThat(merges.contains(id)).isTrue();
            assertThat(merges.contains(UUID.randomUUID())).isFalse();
        }
    }
}
