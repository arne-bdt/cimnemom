package io.github.arnebdt.cimnemom.nmm.change;

import io.github.arnebdt.cimnemom.data.Database;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.UnaryOperator;
import tools.jackson.databind.json.JsonMapper;

/** Keeps the change sets of all datasets. */
// [impl->dsn~change-sets~1]
public interface ChangeSetLog {

    /** Add a change set. The branch must not have a different open change set for the same target. */
    void add(String dataset, ChangeSet set);

    Optional<ChangeSet> get(String dataset, UUID id);

    /** The change sets from new to old. A value that is null selects all. */
    List<ChangeSet> list(String dataset, String branch, ChangeSet.Status status, int limit);

    /** Change a change set. No other change occurs at the same time. If the function gives an error, nothing changes. */
    ChangeSet update(String dataset, UUID id, UnaryOperator<ChangeSet> change);

    void delete(String dataset);

    static VersionException unknown(UUID id) {
        return new VersionException(Code.NOT_FOUND, "There is no change set " + id);
    }

    static VersionException exists(ChangeSet set) {
        return new VersionException(Code.EXISTS, "The branch " + set.branch() + " has an open change set for the branch " + set.into() + ".");
    }

    /** For a service without a database. */
    final class Memory implements ChangeSetLog {
        private final Map<String, TreeMap<String, ChangeSet>> sets = new java.util.HashMap<>();

        private TreeMap<String, ChangeSet> of(String dataset) {
            return sets.computeIfAbsent(dataset.toLowerCase(Locale.ROOT), name -> new TreeMap<>());
        }

        private void put(String dataset, ChangeSet set) {
            if (set.status().isOpen() && of(dataset).values().stream().anyMatch(other -> other.status().isOpen() && !other.id().equals(set.id())
                    && other.branch().equals(set.branch()) && other.into().equals(set.into()))) {
                throw exists(set);
            }
            of(dataset).put(set.id().toString(), set);
        }

        @Override
        public synchronized void add(String dataset, ChangeSet set) {
            put(dataset, set);
        }

        @Override
        public synchronized Optional<ChangeSet> get(String dataset, UUID id) {
            return Optional.ofNullable(of(dataset).get(id.toString()));
        }

        @Override
        public synchronized List<ChangeSet> list(String dataset, String branch, ChangeSet.Status status, int limit) {
            return of(dataset).descendingMap().values().stream().filter(set -> branch == null || set.branch().equals(branch))
                    .filter(set -> status == null || set.status() == status).limit(limit).toList();
        }

        @Override
        public synchronized ChangeSet update(String dataset, UUID id, UnaryOperator<ChangeSet> change) {
            var next = change.apply(get(dataset, id).orElseThrow(() -> unknown(id)));
            put(dataset, next);
            return next;
        }

        @Override
        public synchronized void delete(String dataset) {
            sets.remove(dataset.toLowerCase(Locale.ROOT));
        }
    }

    /** The table change_set. */
    record Postgres(Database database) implements ChangeSetLog {

        private static final JsonMapper JSON = JsonMapper.shared();

        @Override
        public void add(String dataset, ChangeSet set) {
            write(set, connection -> {
                try (var statement = connection.prepareStatement("INSERT INTO change_set (id, dataset, branch, target, status, content) VALUES (?, lower(?), ?, ?, ?, ?)")) {
                    statement.setObject(1, set.id());
                    statement.setString(2, dataset);
                    statement.setString(3, set.branch());
                    statement.setString(4, set.into());
                    statement.setString(5, set.status().name());
                    statement.setString(6, JSON.writeValueAsString(set));
                    return statement.executeUpdate();
                }
            });
        }

        private <T> T write(ChangeSet set, Database.Action<T> action) {
            try {
                return database.write(action);
            } catch (Database.DatabaseException e) {
                throw e.isDuplicate() ? exists(set) : e;
            }
        }

        private static List<ChangeSet> select(Connection connection, String rest, Object... values) throws SQLException {
            try (var statement = connection.prepareStatement("SELECT content FROM change_set WHERE dataset = lower(?) " + rest)) {
                for (int i = 0; i < values.length; i++) {
                    statement.setObject(i + 1, values[i]);
                }
                var found = new ArrayList<ChangeSet>();
                try (var rows = statement.executeQuery()) {
                    while (rows.next()) {
                        found.add(JSON.readValue(rows.getString(1), ChangeSet.class));
                    }
                }
                return found;
            }
        }

        @Override
        public Optional<ChangeSet> get(String dataset, UUID id) {
            return database.read(connection -> select(connection, "AND id = ?", dataset, id)).stream().findFirst();
        }

        @Override
        public List<ChangeSet> list(String dataset, String branch, ChangeSet.Status status, int limit) {
            var condition = new StringBuilder();
            var values = new ArrayList<Object>(List.of(dataset));
            if (branch != null) {
                condition.append("AND branch = ? ");
                values.add(branch);
            }
            if (status != null) {
                condition.append("AND status = ? ");
                values.add(status.name());
            }
            return database.read(connection -> select(connection, condition + "ORDER BY id DESC LIMIT " + limit, values.toArray()));
        }

        @Override
        public ChangeSet update(String dataset, UUID id, UnaryOperator<ChangeSet> change) {
            var old = get(dataset, id).orElseThrow(() -> unknown(id));
            return write(old, connection -> {
                var next = change.apply(select(connection, "AND id = ? FOR UPDATE", dataset, id).stream().findFirst().orElseThrow(() -> unknown(id)));
                try (var statement = connection.prepareStatement("UPDATE change_set SET status = ?, content = ? WHERE id = ?")) {
                    statement.setString(1, next.status().name());
                    statement.setString(2, JSON.writeValueAsString(next));
                    statement.setObject(3, id);
                    statement.executeUpdate();
                    return next;
                }
            });
        }

        @Override
        public void delete(String dataset) {
            database.write(connection -> {
                try (var statement = connection.prepareStatement("DELETE FROM change_set WHERE dataset = lower(?)")) {
                    statement.setString(1, dataset);
                    return statement.executeUpdate();
                }
            });
        }
    }
}
