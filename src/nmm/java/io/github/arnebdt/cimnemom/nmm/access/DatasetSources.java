package io.github.arnebdt.cimnemom.nmm.access;

import io.github.arnebdt.cimnemom.data.Database;
import io.github.arnebdt.cimnemom.nmm.model.DatasetType;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Remembers the type of each dataset, and from which dataset a study comes. The answer must not depend on data in the store, because an operator can unload it,
 * and because somebody can delete the source and use its name again. The store does not distinguish the case of a name. Thus all names
 * here are in lower case.
 */
// [impl->dsn~dataset-permissions~2]
// [impl->dsn~dataset-types~4]
public interface DatasetSources {

    /**
     * What the service knows about a dataset.
     *
     * @param source  the dataset that the permissions come from, or the dataset itself
     * @param type    master data or a study
     * @param creator the user who made the copy, or null
     */
    record Entry(String source, DatasetType type, String creator) {
    }

    Optional<Entry> find(String dataset);

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    /** Replace the entry of a new dataset. */
    void put(String dataset, Entry entry);

    void delete(String dataset);

    /** For a service without a database. */
    final class Memory implements DatasetSources {
        private final Map<String, Entry> entries = new ConcurrentHashMap<>();

        @Override
        public Optional<Entry> find(String dataset) {
            return Optional.ofNullable(entries.get(key(dataset)));
        }

        @Override
        public void put(String dataset, Entry entry) {
            entries.put(key(dataset), new Entry(key(entry.source()), entry.type(), entry.creator()));
        }

        @Override
        public void delete(String dataset) {
            entries.remove(key(dataset));
        }
    }

    /** The table dataset_source. */
    final class Postgres implements DatasetSources {
        private final Database database;

        public Postgres(Database database) {
            this.database = database;
        }

        @Override
        public Optional<Entry> find(String dataset) {
            return database.read(connection -> {
                try (var statement = connection.prepareStatement("SELECT source, type, creator FROM dataset_source WHERE dataset = ?")) {
                    statement.setString(1, key(dataset));
                    try (var rows = statement.executeQuery()) {
                        if (!rows.next()) {
                            return Optional.empty();
                        }
                        return Optional.of(new Entry(rows.getString(1), DatasetType.valueOf(rows.getString(2)), rows.getString(3)));
                    }
                }
            });
        }

        @Override
        public void put(String dataset, Entry entry) {
            database.write(connection -> {
                try (var statement = connection.prepareStatement("INSERT INTO dataset_source (dataset, source, type, creator) VALUES (?, ?, ?, ?) "
                        + "ON CONFLICT (dataset) DO UPDATE SET source = excluded.source, type = excluded.type, creator = excluded.creator")) {
                    statement.setString(1, key(dataset));
                    statement.setString(2, key(entry.source()));
                    statement.setString(3, entry.type().name());
                    statement.setString(4, entry.creator());
                    return statement.executeUpdate();
                }
            });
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
