package io.github.arnebdt.cimnemom.nmm.access;

import io.github.arnebdt.cimnemom.data.Database;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Remembers which datasets contain official data. The store does not distinguish the case of a name. */
// [impl->dsn~official-data~1]
public interface OfficialDatasets {

    boolean contains(String dataset);

    void set(String dataset, boolean isOfficial);

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    /** For a service without a database. */
    final class Memory implements OfficialDatasets {
        private final Set<String> names = ConcurrentHashMap.newKeySet();

        @Override
        public boolean contains(String dataset) {
            return names.contains(key(dataset));
        }

        @Override
        public void set(String dataset, boolean isOfficial) {
            if (isOfficial) {
                names.add(key(dataset));
            } else {
                names.remove(key(dataset));
            }
        }
    }

    /** The table official_dataset. */
    final class Postgres implements OfficialDatasets {
        private final Database database;

        public Postgres(Database database) {
            this.database = database;
        }

        @Override
        public boolean contains(String dataset) {
            return database.read(connection -> {
                try (var statement = connection.prepareStatement("SELECT 1 FROM official_dataset WHERE dataset = ?")) {
                    statement.setString(1, key(dataset));
                    try (var rows = statement.executeQuery()) {
                        return rows.next();
                    }
                }
            });
        }

        @Override
        public void set(String dataset, boolean isOfficial) {
            database.write(connection -> {
                try (var statement = connection.prepareStatement(isOfficial ? "INSERT INTO official_dataset (dataset) VALUES (?) ON CONFLICT DO NOTHING"
                        : "DELETE FROM official_dataset WHERE dataset = ?")) {
                    statement.setString(1, key(dataset));
                    return statement.executeUpdate();
                }
            });
        }
    }
}
