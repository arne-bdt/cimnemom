package io.github.arnebdt.cimnemom.nmm.access;

import io.github.arnebdt.cimnemom.data.Database;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Remembers the merges that this service calculated completely. A user cannot make such an entry. For all other merges, the author
 * can have changed or left out data. If an entry is missing, the service is only more strict.
 */
// [impl->dsn~own-approval~1]
public interface AutomaticMerges {

    void add(UUID commit);

    boolean contains(UUID commit);

    /** For a service without a database. */
    final class Memory implements AutomaticMerges {
        private final Set<UUID> commits = ConcurrentHashMap.newKeySet();

        @Override
        public void add(UUID commit) {
            commits.add(commit);
        }

        @Override
        public boolean contains(UUID commit) {
            return commits.contains(commit);
        }
    }

    /** The table automatic_merge. */
    final class Postgres implements AutomaticMerges {
        private final Database database;

        public Postgres(Database database) {
            this.database = database;
        }

        @Override
        public void add(UUID commit) {
            database.write(connection -> {
                try (var statement = connection.prepareStatement("INSERT INTO automatic_merge (id) VALUES (?) ON CONFLICT (id) DO NOTHING")) {
                    statement.setObject(1, commit);
                    return statement.executeUpdate();
                }
            });
        }

        @Override
        public boolean contains(UUID commit) {
            return database.read(connection -> {
                try (var statement = connection.prepareStatement("SELECT 1 FROM automatic_merge WHERE id = ?")) {
                    statement.setObject(1, commit);
                    try (var rows = statement.executeQuery()) {
                        return rows.next();
                    }
                }
            });
        }
    }
}
