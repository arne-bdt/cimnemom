package io.github.arnebdt.cimnemom.nmm.access;

import io.github.arnebdt.cimnemom.data.Database;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Remembers the type of each dataset, and from which dataset a study comes. The answer must not depend on data in the store, because an operator can unload it,
 * and because somebody can delete the source and use its name again. The store does not distinguish the case of a name. Thus all names
 * here are in lower case.
 */
// [impl->dsn~dataset-permissions~1]
// [impl->dsn~dataset-types~2]
public interface DatasetSources {

    /**
     * What the service knows about a dataset.
     *
     * @param source  the dataset that the permissions come from, or the dataset itself
     * @param type    null if nobody selected a type
     * @param creator the user who made the study, or null
     */
    record Entry(String source, DatasetType type, String creator) {
        /** Only the copy of a study has a different source. */
        static Entry old(String dataset, String source) {
            return new Entry(key(source), key(source).equals(key(dataset)) ? null : DatasetType.STUDY, null);
        }
    }

    Optional<Entry> find(String dataset);

    default Optional<String> get(String dataset) {
        return find(dataset).map(Entry::source);
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    /** Replace the entry of a new dataset. */
    void put(String dataset, Entry entry);

    /** Add the source of an old dataset. If the dataset has a source now, this changes nothing. */
    void add(String dataset, String source);

    /** Change the type of a dataset that has an entry. */
    void setType(String dataset, DatasetType type);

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
        public void add(String dataset, String source) {
            entries.putIfAbsent(key(dataset), Entry.old(dataset, source));
        }

        @Override
        public void setType(String dataset, DatasetType type) {
            entries.computeIfPresent(key(dataset), (name, entry) -> new Entry(entry.source(), type, entry.creator()));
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
                        var type = rows.getString(2);
                        return Optional.of(new Entry(rows.getString(1), type == null ? null : DatasetType.valueOf(type), rows.getString(3)));
                    }
                }
            });
        }

        private void insert(String dataset, Entry entry, String conflict) {
            database.write(connection -> {
                try (var statement = connection.prepareStatement("INSERT INTO dataset_source (dataset, source, type, creator) VALUES (?, ?, ?, ?) ON CONFLICT (dataset) DO " + conflict)) {
                    statement.setString(1, key(dataset));
                    statement.setString(2, key(entry.source()));
                    statement.setString(3, entry.type() == null ? null : entry.type().name());
                    statement.setString(4, entry.creator());
                    return statement.executeUpdate();
                }
            });
        }

        @Override
        public void put(String dataset, Entry entry) {
            insert(dataset, entry, "UPDATE SET source = excluded.source, type = excluded.type, creator = excluded.creator");
        }

        @Override
        public void add(String dataset, String source) {
            insert(dataset, Entry.old(dataset, source), "NOTHING");
        }

        @Override
        public void setType(String dataset, DatasetType type) {
            database.write(connection -> {
                try (var statement = connection.prepareStatement("UPDATE dataset_source SET type = ? WHERE dataset = ?")) {
                    statement.setString(1, type.name());
                    statement.setString(2, key(dataset));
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
