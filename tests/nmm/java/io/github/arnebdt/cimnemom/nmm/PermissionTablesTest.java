package io.github.arnebdt.cimnemom.nmm;

import io.github.arnebdt.cimnemom.data.Database;
import io.github.arnebdt.cimnemom.nmm.access.AutomaticMerges;
import io.github.arnebdt.cimnemom.nmm.access.DatasetSources;
import io.github.arnebdt.cimnemom.nmm.access.OfficialDatasets;
import io.github.arnebdt.cimnemom.nmm.change.ChangeSet;
import io.github.arnebdt.cimnemom.nmm.change.ChangeSetLog;
import io.github.arnebdt.cimnemom.nmm.project.Project;
import io.github.arnebdt.cimnemom.nmm.project.ProjectLog;
import io.github.arnebdt.cimnemom.nmm.settings.SettingsStore;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The database gives the same answers as the memory, and it keeps them. */
@Testcontainers
class PermissionTablesTest {

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");

    private static Database open() {
        return Database.open(new Database.Settings(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword(), 2, null), "nmm").orElseThrow();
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

    // [utest->dsn~official-data~1]
    @Test
    void keepsTheOfficialDatasets() {
        var memory = new OfficialDatasets.Memory();
        mark(memory);
        assertThat(memory.contains("grid")).isTrue();
        try (var database = open()) {
            mark(new OfficialDatasets.Postgres(database));
        }
        try (var database = open()) {
            var official = new OfficialDatasets.Postgres(database);
            assertThat(official.contains("grid")).isTrue();
            assertThat(official.contains("old")).isFalse();
        }
    }

    private static void mark(OfficialDatasets official) {
        official.set("Grid", true);
        official.set("GRID", true);
        official.set("old", true);
        official.set("Old", false);
    }

    // [utest->dsn~user-settings~4]
    @Test
    void keepsTheSettings() {
        settings(new SettingsStore.Memory());
        try (var database = open()) {
            settings(new SettingsStore.Postgres(database));
        }
        try (var database = open()) {
            examine(new SettingsStore.Postgres(database));
        }
    }

    private static JsonNode value(String json) {
        return JsonMapper.shared().readTree(json);
    }

    private static void settings(SettingsStore log) {
        log.setDefault("a", new SettingsStore.Default(value("1"), true));
        log.setDefault("a", new SettingsStore.Default(value("[\"ä\"]"), false));
        log.set("anna", "a", value("1"));
        log.set("anna", "a", value("\"dark\""));
        log.set("anna", "b", value("2"));
        log.set("max", "a", value("3"));
        log.delete("anna", "b");
        log.delete("nobody", "b");
        examine(log);
    }

    private static void examine(SettingsStore log) {
        assertThat(log.defaults()).isEqualTo(Map.of("a", new SettingsStore.Default(value("[\"ä\"]"), false)));
        assertThat(log.of("anna")).isEqualTo(Map.of("a", value("\"dark\"")));
        assertThat(log.of("nobody")).isEmpty();
    }

    // [utest->dsn~own-approval~2]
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

    private static ChangeSet changeSet(UUID id, String branch, ChangeSet.Status status) {
        return ChangeSet.of(id, branch, "main", new ChangeSet.Entry(Instant.parse("2026-01-01T00:00:00.123456Z"), "anna", "Änderung \\u0000", status, null, null));
    }

    private static ChangeSet.Entry entry(ChangeSet.Status status) {
        return new ChangeSet.Entry(Instant.parse("2026-01-02T00:00:00Z"), "max", null, status, null, "text");
    }

    // [utest->dsn~change-sets~1]
    // [utest->dsn~change-set-status~1]
    @Test
    void keepsTheChangeSets() throws Exception {
        for (var isMemory : new boolean[] {true, false}) {
            var ids = Stream.generate(UUID::randomUUID).limit(3).sorted(Comparator.comparing(UUID::toString)).toList();
            List<ChangeSet> before;
            try (var database = open()) {
                var log = isMemory ? new ChangeSetLog.Memory() : new ChangeSetLog.Postgres(database);
                changeSets(log, ids);
                before = log.list("grid", null, null, 10);
                assertThat(before).extracting(ChangeSet::id).containsExactly(ids.get(2), ids.get(1), ids.get(0));
            }
            if (!isMemory) {
                try (var database = open()) {
                    var log = new ChangeSetLog.Postgres(database);
                    assertThat(log.list("grid", null, null, 10)).isEqualTo(before);
                    log.delete("GRID");
                    assertThat(log.list("grid", null, null, 10)).isEmpty();
                }
            }
        }
    }

    private static void changeSets(ChangeSetLog log, List<UUID> ids) throws Exception {
        var set = changeSet(ids.get(0), "a", ChangeSet.Status.IN_REVIEW);
        log.add("Grid", set);
        assertThat(log.get("grid", set.id())).contains(set);
        assertThat(log.get("other", set.id())).isEmpty();
        assertThatThrownBy(() -> log.add("GRID", changeSet(ids.get(1), "a", ChangeSet.Status.DRAFT))).isInstanceOf(VersionException.class).hasMessageContaining("open change set");
        log.add("grid", changeSet(ids.get(1), "b", ChangeSet.Status.DRAFT));

        // Two users decide at the same time. Only one of them succeeds.
        var successes = new AtomicInteger();
        try (var threads = Executors.newFixedThreadPool(2)) {
            for (int i = 0; i < 2; i++) {
                threads.submit(() -> log.update("grid", set.id(), current -> {
                    if (current.status() != ChangeSet.Status.IN_REVIEW) {
                        throw new VersionException(VersionException.Code.PRECONDITION_FAILED, "late");
                    }
                    successes.incrementAndGet();
                    return current.with(entry(ChangeSet.Status.REJECTED));
                }));
            }
        }
        assertThat(successes).hasValue(1);
        assertThat(log.get("grid", set.id()).orElseThrow().history()).hasSize(2);

        // The rejected change set permits a new one. Then it cannot open again.
        log.add("grid", changeSet(ids.get(2), "a", ChangeSet.Status.DRAFT));
        assertThatThrownBy(() -> log.update("grid", set.id(), current -> current.with(entry(ChangeSet.Status.DRAFT)))).hasMessageContaining("open change set");
        assertThat(log.list("grid", "a", null, 10)).hasSize(2);
        assertThat(log.list("grid", null, ChangeSet.Status.DRAFT, 10)).hasSize(2);
        assertThat(log.list("grid", null, null, 1)).hasSize(1);
        assertThatThrownBy(() -> log.update("grid", UUID.randomUUID(), current -> current)).hasMessageContaining("There is no change set");
    }

    private static Project project(UUID id, String branch) {
        return JsonMapper.shared().readValue("""
                {"id":"%s","branch":"%s","title":"Süd","target":"2030-01-01","parent":"main","needs":[],"status":"PLANNED","closed":false,"author":"anna",
                "created":"2026-01-01T00:00:00Z","changedBy":"anna","changed":"2026-01-01T00:00:00Z","history":[]}""".formatted(id, branch), Project.class);
    }

    private static Project withStatus(Project old, String status, boolean isClosed) {
        var node = (tools.jackson.databind.node.ObjectNode) JsonMapper.shared().valueToTree(old);
        return JsonMapper.shared().treeToValue(node.put("status", status).put("closed", isClosed), Project.class);
    }

    // [utest->dsn~project-records~1]
    @Test
    void keepsTheProjects() {
        var ids = Stream.generate(UUID::randomUUID).limit(3).sorted(Comparator.comparing(UUID::toString)).toList();
        projects(new ProjectLog.Memory(), ids);
        try (var database = open()) {
            projects(new ProjectLog.Postgres(database), ids);
        }
        try (var database = open()) {
            var log = new ProjectLog.Postgres(database);
            assertThat(log.list("grid")).extracting(Project::id).containsExactlyElementsOf(ids);
            assertThat(log.get("grid", ids.get(1))).contains(project(ids.get(1), "b"));
            log.delete("Grid", ids.get(1));
            assertThat(log.list("grid")).hasSize(2);
            log.delete("GRID");
            assertThat(log.list("grid")).isEmpty();
            assertThat(log.datasets()).isEmpty();
        }
    }

    private static void projects(ProjectLog log, List<UUID> ids) {
        log.add("Grid", project(ids.get(0), "a"));
        log.add("grid", project(ids.get(1), "b"));
        assertThatThrownBy(() -> log.add("GRID", project(ids.get(2), "a"))).isInstanceOf(VersionException.class).hasMessageContaining("has a project");
        assertThat(log.datasets()).containsExactly("grid");
        assertThat(log.ofBranch("GRID", "a")).contains(project(ids.get(0), "a"));
        assertThat(log.ofBranch("other", "a")).isEmpty();
        assertThatThrownBy(() -> log.update("grid", ids.get(0), current -> {
            throw new VersionException(VersionException.Code.PRECONDITION_FAILED, "late");
        })).hasMessageContaining("late");
        // After the deletion of the branch, a new project can use its name.
        log.update("grid", ids.get(0), current -> withStatus(current, "CANCELLED", true));
        log.add("grid", project(ids.get(2), "a"));
        assertThat(log.ofBranch("grid", "a")).contains(project(ids.get(2), "a"));
        assertThat(log.list("GRID")).hasSize(3);
        assertThatThrownBy(() -> log.update("grid", UUID.randomUUID(), current -> current)).hasMessageContaining("There is no project");
    }
}
