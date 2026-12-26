package io.github.arnebdt.cimnemom.nmm.access;

import io.github.arnebdt.cimnemom.data.Database;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Remembers from which dataset a scenario comes. The answer must not depend on data in the store, because an operator can unload it,
 * and because somebody can delete the source and use its name again. The store does not distinguish the case of a name. Thus all names
 * here are in lower case.
 */
// [impl->dsn~dataset-permissions~1]
public interface DatasetSources {

    Optional<String> get(String dataset);

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    /** Replace the source of a new dataset. */
    void put(String dataset, String source);

    /** Add the source of an old dataset. If the dataset has a source now, this changes nothing. */
    void add(String dataset, String source);

    void delete(String dataset);

    /** For a service without a database. */
    final class Memory implements DatasetSources {
        private final Map<String, String> sources = new ConcurrentHashMap<>();

        @Override
        public Optional<String> get(String dataset) {
            return Optional.ofNullable(sources.get(key(dataset)));
        }

        @Override
        public void put(String dataset, String source) {
            sources.put(key(dataset), key(source));
        }

        @Override
        public void add(String dataset, String source) {
            sources.putIfAbsent(key(dataset), key(source));
        }

        @Override
        public void delete(String dataset) {
            sources.remove(key(dataset));
        }
    }

    /** The table dataset_source. */
    final class Postgres implements DatasetSources {
        private final Database database;

        public Postgres(Database database) {
            this.database = database;
        }

        @Override
        public Optional<String> get(String dataset) {
            return database.read(connection -> {
                try (var statement = connection.prepareStatement("SELECT source FROM dataset_source WHERE dataset = ?")) {
                    statement.setString(1, key(dataset));
                    try (var rows = statement.executeQuery()) {
                        return rows.next() ? Optional.of(rows.getString(1)) : Optional.empty();
                    }
                }
            });
        }

        private void insert(String dataset, String source, String conflict) {
            database.write(connection -> {
                try (var statement = connection.prepareStatement("INSERT INTO dataset_source (dataset, source) VALUES (?, ?) ON CONFLICT (dataset) DO " + conflict)) {
                    statement.setString(1, key(dataset));
                    statement.setString(2, key(source));
                    return statement.executeUpdate();
                }
            });
        }

        @Override
        public void put(String dataset, String source) {
            insert(dataset, source, "UPDATE SET source = excluded.source");
        }

        @Override
        public void add(String dataset, String source) {
            insert(dataset, source, "NOTHING");
        }

        @Override
        public void delete(String dataset) {
            database.write(connection -> {
                try (var statement = connection.prepareStatement("DELETE FROM dataset_source WHERE dataset = ?")) {
                    statement.setString(1, key(dataset));
                    return statement.executeUpdate();
                }
            });
        }
    }
}
