package io.github.arnebdt.cimnemom.nmm.access;

import io.github.arnebdt.cimnemom.data.Database;
import io.github.arnebdt.cimnemom.nmm.store.Version;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import tools.jackson.databind.json.JsonMapper;

/** Keeps all versions of the grants. Nobody can change an old version. */
// [impl->dsn~grant-history~2]
public interface GrantLog {

    /**
     * One version.
     *
     * @param number 0 for the grants before the first change
     */
    record Version(long number, Instant time, String author, Grants grants) {
        static final Version DEFAULT = new Version(0, null, null, Grants.DEFAULT);
    }

    Version newest();

    /** The versions from new to old. */
    List<Version> history(int limit);

    /** The same as history, but with the grants before the first change as the last entry. An administrator can restore them. */
    default List<Version> completeHistory(int limit) {
        return Stream.concat(history(limit).stream(), Stream.of(Version.DEFAULT)).limit(limit).toList();
    }

    /** Add a version. The number must be the number of the newest version. */
    Version add(long expected, String author, Grants grants);

    static VersionException outdated() {
        return new VersionException(Code.PRECONDITION_FAILED, "A different administrator changed the permissions. Read them again.");
    }

    /** For a service without a database. */
    final class Memory implements GrantLog {
        private final List<Version> versions = new ArrayList<>();

        @Override
        public synchronized Version newest() {
            return versions.isEmpty() ? Version.DEFAULT : versions.getLast();
        }

        @Override
        public synchronized List<Version> history(int limit) {
            return versions.reversed().stream().limit(limit).toList();
        }

        @Override
        public synchronized Version add(long expected, String author, Grants grants) {
            if (newest().number() != expected) {
                throw outdated();
            }
            versions.add(new Version(expected + 1, Instant.now(), author, grants));
            return versions.getLast();
        }
    }

    /** The table grant_version. */
    final class Postgres implements GrantLog {
        private static final JsonMapper JSON = JsonMapper.shared();
        private final Database database;

        public Postgres(Database database) {
            this.database = database;
        }

        private List<Version> select(int limit) {
            return database.read(connection -> {
                try (var statement = connection.prepareStatement("SELECT number, time, author, grants FROM grant_version ORDER BY number DESC LIMIT ?")) {
                    statement.setInt(1, limit);
                    var found = new ArrayList<Version>();
                    try (var rows = statement.executeQuery()) {
                        while (rows.next()) {
                            found.add(new Version(rows.getLong(1), rows.getTimestamp(2).toInstant(), rows.getString(3), JSON.readValue(rows.getString(4), Grants.class)));
                        }
                    }
                    return found;
                }
            });
        }

        @Override
        public Version newest() {
            return select(1).stream().findFirst().orElse(Version.DEFAULT);
        }

        @Override
        public List<Version> history(int limit) {
            return select(limit);
        }

        @Override
        public Version add(long expected, String author, Grants grants) {
            if (newest().number() != expected) {
                throw outdated();
            }
            var version = new Version(expected + 1, Instant.now(), author, grants);
            try {
                database.write(connection -> {
                    try (var statement = connection.prepareStatement("INSERT INTO grant_version (number, time, author, grants) VALUES (?, ?, ?, ?)")) {
                        statement.setLong(1, version.number());
                        statement.setTimestamp(2, Timestamp.from(version.time()));
                        statement.setString(3, author);
                        statement.setString(4, JSON.writeValueAsString(grants));
                        return statement.executeUpdate();
                    }
                });
            } catch (Database.DatabaseException e) {
                // The number is the key of the table. Two administrators can not use the same number.
                throw e.isDuplicate() ? outdated() : e;
            }
            return version;
        }
    }
}
