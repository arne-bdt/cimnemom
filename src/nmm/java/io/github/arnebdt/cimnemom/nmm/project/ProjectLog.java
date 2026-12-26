package io.github.arnebdt.cimnemom.nmm.project;

import io.github.arnebdt.cimnemom.data.Database;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.UnaryOperator;
import tools.jackson.databind.json.JsonMapper;

/** Keeps the projects of all datasets. */
// [impl->dsn~project-records~1]
public interface ProjectLog {

    /** Add a project. Its branch must not have a different project. */
    void add(String dataset, Project project);

    Optional<Project> get(String dataset, UUID id);

    /** The project of a branch that exists. */
    Optional<Project> ofBranch(String dataset, String branch);

    /** All projects from old to new. */
    List<Project> list(String dataset);

    /** The datasets that contain an open project. */
    List<String> datasets();

    /** Change a project. No other change of it occurs at the same time. If the function gives an error, nothing changes. */
    Project update(String dataset, UUID id, UnaryOperator<Project> change);

    void delete(String dataset, UUID id);

    void delete(String dataset);

    static VersionException unknown(UUID id) {
        return new VersionException(Code.NOT_FOUND, "There is no project " + id);
    }

    static VersionException exists(Project project) {
        return new VersionException(Code.EXISTS, "The branch " + project.branch() + " has a project.");
    }

    /** For a service without a database. */
    final class Memory implements ProjectLog {
        private final Map<String, TreeMap<String, Project>> projects = new HashMap<>();

        private TreeMap<String, Project> of(String dataset) {
            return projects.getOrDefault(dataset.toLowerCase(Locale.ROOT), new TreeMap<>());
        }

        @Override
        public synchronized void add(String dataset, Project project) {
            if (ofBranch(dataset, project.branch()).isPresent()) {
                throw exists(project);
            }
            projects.computeIfAbsent(dataset.toLowerCase(Locale.ROOT), name -> new TreeMap<>()).put(project.id().toString(), project);
        }

        @Override
        public synchronized Optional<Project> get(String dataset, UUID id) {
            return Optional.ofNullable(of(dataset).get(id.toString()));
        }

        @Override
        public synchronized Optional<Project> ofBranch(String dataset, String branch) {
            return of(dataset).values().stream().filter(project -> project.branch().equals(branch) && !project.closed()).findFirst();
        }

        @Override
        public synchronized List<Project> list(String dataset) {
            return List.copyOf(of(dataset).values());
        }

        @Override
        public synchronized List<String> datasets() {
            return projects.entrySet().stream().filter(e -> e.getValue().values().stream().anyMatch(Project::isOpen)).map(Map.Entry::getKey).toList();
        }

        @Override
        public synchronized Project update(String dataset, UUID id, UnaryOperator<Project> change) {
            var next = change.apply(get(dataset, id).orElseThrow(() -> unknown(id)));
            of(dataset).put(id.toString(), next);
            return next;
        }

        @Override
        public synchronized void delete(String dataset, UUID id) {
            of(dataset).remove(id.toString());
        }

        @Override
        public synchronized void delete(String dataset) {
            projects.remove(dataset.toLowerCase(Locale.ROOT));
        }
    }

    /** The table project. */
    record Postgres(Database database) implements ProjectLog {

        private static final JsonMapper JSON = JsonMapper.shared();

        @Override
        public void add(String dataset, Project project) {
            try {
                database.write(connection -> {
                    try (var statement = connection.prepareStatement("INSERT INTO project (id, dataset, branch, is_open, closed, content) VALUES (?, lower(?), ?, ?, ?, ?)")) {
                        statement.setObject(1, project.id());
                        statement.setString(2, dataset);
                        statement.setString(3, project.branch());
                        statement.setBoolean(4, project.isOpen());
                        statement.setBoolean(5, project.closed());
                        statement.setString(6, JSON.writeValueAsString(project));
                        return statement.executeUpdate();
                    }
                });
            } catch (Database.DatabaseException e) {
                throw e.isDuplicate() ? exists(project) : e;
            }
        }

        private static List<Project> select(Connection connection, String rest, Object... values) throws SQLException {
            try (var statement = connection.prepareStatement("SELECT content FROM project WHERE dataset = lower(?) " + rest)) {
                for (int i = 0; i < values.length; i++) {
                    statement.setObject(i + 1, values[i]);
                }
                var found = new ArrayList<Project>();
                try (var rows = statement.executeQuery()) {
                    while (rows.next()) {
                        found.add(JSON.readValue(rows.getString(1), Project.class));
                    }
                }
                return found;
            }
        }

        @Override
        public Optional<Project> get(String dataset, UUID id) {
            return database.read(connection -> select(connection, "AND id = ?", dataset, id)).stream().findFirst();
        }

        @Override
        public Optional<Project> ofBranch(String dataset, String branch) {
            return database.read(connection -> select(connection, "AND branch = ? AND NOT closed", dataset, branch)).stream().findFirst();
        }

        @Override
        public List<Project> list(String dataset) {
            return database.read(connection -> select(connection, "ORDER BY id", dataset));
        }

        @Override
        public List<String> datasets() {
            return database.read(connection -> {
                try (var statement = connection.prepareStatement("SELECT DISTINCT dataset FROM project WHERE is_open"); var rows = statement.executeQuery()) {
                    var names = new ArrayList<String>();
                    while (rows.next()) {
                        names.add(rows.getString(1));
                    }
                    return names;
                }
            });
        }

        @Override
        public Project update(String dataset, UUID id, UnaryOperator<Project> change) {
            return database.write(connection -> {
                var next = change.apply(select(connection, "AND id = ? FOR UPDATE", dataset, id).stream().findFirst().orElseThrow(() -> unknown(id)));
                try (var statement = connection.prepareStatement("UPDATE project SET is_open = ?, closed = ?, content = ? WHERE id = ?")) {
                    statement.setBoolean(1, next.isOpen());
                    statement.setBoolean(2, next.closed());
                    statement.setString(3, JSON.writeValueAsString(next));
                    statement.setObject(4, id);
                    statement.executeUpdate();
                    return next;
                }
            });
        }

        @Override
        public void delete(String dataset, UUID id) {
            database.write(connection -> {
                try (var statement = connection.prepareStatement("DELETE FROM project WHERE dataset = lower(?) AND id = ?")) {
                    statement.setString(1, dataset);
                    statement.setObject(2, id);
                    return statement.executeUpdate();
                }
            });
        }

        @Override
        public void delete(String dataset) {
            database.write(connection -> {
                try (var statement = connection.prepareStatement("DELETE FROM project WHERE dataset = lower(?)")) {
                    statement.setString(1, dataset);
                    return statement.executeUpdate();
                }
            });
        }
    }
}
