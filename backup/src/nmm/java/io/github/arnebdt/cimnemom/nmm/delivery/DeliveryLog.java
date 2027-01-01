package io.github.arnebdt.cimnemom.nmm.delivery;

import io.github.arnebdt.cimnemom.data.Database;
import io.github.arnebdt.cimnemom.data.Sql;
import io.github.arnebdt.cimnemom.nmm.delivery.FileResult.Result;
import io.github.arnebdt.cimnemom.nmm.delivery.Runs.Status;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import tools.jackson.databind.json.JsonMapper;

/**
 * Changes the archives and their runs.
 *
 * <p>The row of the archive is the lock between servers: a new file only prevents a deletion, the ends of runs wait for each other, and a deletion
 * waits for all other changes.
 */
// [impl->dsn~archive-runs~1]
final class DeliveryLog {

    /** An import with its number in the database. */
    record OpenRun(long id, String author, Status status) {
    }

    /** The kinds of locks for a hash and for an identifier. */
    private static final int HASH_LOCK = 0x61726368;
    private static final int IDENTIFIER_LOCK = 0x61726369;

    private final Database database;
    private final SetBuilder sets;

    DeliveryLog(Database database, SetBuilder sets) {
        this.database = database;
        this.sets = sets;
    }

    private static final Sql.Reader<DeliveryArchive> ARCHIVE = row -> new DeliveryArchive(row.getLong("id"), row.getString("name"), Sql.texts(row, "profiles"),
            Duration.ofSeconds(row.getLong("longest_s")));

    List<DeliveryArchive> archives() {
        return database.read(connection -> Sql.query(connection, "SELECT * FROM delivery_archive ORDER BY lower(name)", ARCHIVE));
    }

    Optional<DeliveryArchive> archive(String name) {
        return database.read(connection -> Sql.query(connection, "SELECT * FROM delivery_archive WHERE lower(name) = lower(?)", ARCHIVE, name)).stream().findFirst();
    }

    /** Make an archive, or change its settings. The sets that exist do not change. */
    void put(String name, List<String> profiles, Duration longest) {
        database.write(connection -> Sql.update(connection, """
                INSERT INTO delivery_archive (name, profiles, longest_s, created) VALUES (?, ?, ?, ?)
                ON CONFLICT (lower(name)) DO UPDATE SET profiles = excluded.profiles, longest_s = excluded.longest_s""",
                name, profiles.toArray(String[]::new), longest.toSeconds(), Instant.now()));
    }

    /** Delete an archive without imports. */
    void delete(DeliveryArchive archive) {
        database.write(connection -> {
            lockForDeletion(connection, archive.id());
            if (!Sql.query(connection, "SELECT id FROM delivery_run WHERE archive = ? LIMIT 1", row -> row.getLong(1), archive.id()).isEmpty()) {
                throw new VersionException(Code.IN_USE, "The archive " + archive.name() + " contains imports. Delete them first.");
            }
            // An upload that stopped can leave a base without a file.
            Sql.update(connection, "DELETE FROM delivered_set WHERE archive = ?", archive.id());
            Sql.update(connection, "DELETE FROM delivered_model WHERE archive = ?", archive.id());
            Sql.update(connection, "DELETE FROM delivered_content WHERE archive = ?", archive.id());
            return Sql.update(connection, "DELETE FROM delivery_archive WHERE id = ?", archive.id());
        });
    }

    private static final Sql.Reader<Long> ID = row -> row.getLong(1);

    /** Wait for all other changes of the archive, and prevent new ones. */
    private static void lockForDeletion(Connection connection, long archive) throws SQLException {
        requireArchive(Sql.query(connection, "SELECT id FROM delivery_archive WHERE id = ? FOR UPDATE", ID, archive));
    }

    /** Wait for the ends of other runs. New files can arrive at the same time. */
    private static void lockForEnd(Connection connection, long archive) throws SQLException {
        requireArchive(Sql.query(connection, "SELECT id FROM delivery_archive WHERE id = ? FOR NO KEY UPDATE", ID, archive));
    }

    /** Only prevent a deletion. */
    private static void lockForFile(Connection connection, long archive) throws SQLException {
        requireArchive(Sql.query(connection, "SELECT id FROM delivery_archive WHERE id = ? FOR KEY SHARE", ID, archive));
    }

    private static void requireArchive(List<Long> rows) {
        if (rows.isEmpty()) {
            throw new VersionException(Code.NOT_FOUND, "Somebody deleted the archive.");
        }
    }

    UUID start(long archive, String author, String process) {
        var id = UUID.randomUUID();
        database.write(connection -> {
            lockForFile(connection, archive);
            return Sql.update(connection, "INSERT INTO delivery_run (public_id, archive, author, process, status, started) VALUES (?, ?, ?, ?, 'OPEN', ?)",
                    id, archive, author, process, Instant.now());
        });
        return id;
    }

    Optional<OpenRun> run(long archive, UUID id) {
        return database.read(connection -> Sql.query(connection, "SELECT id, author, status FROM delivery_run WHERE archive = ? AND public_id = ?",
                row -> new OpenRun(row.getLong("id"), row.getString("author"), Status.valueOf(row.getString("status"))), archive, id)).stream().findFirst();
    }

    /** The runs that got no file for a long time. Their client does not operate any more. */
    List<Long> forgotten(long archive, Duration age) {
        var limit = Instant.now().minus(age);
        return database.read(connection -> Sql.query(connection, """
                SELECT r.id FROM delivery_run r WHERE r.archive = ? AND r.status = 'OPEN' AND r.started < ?
                  AND NOT EXISTS (SELECT FROM delivery_run_model m WHERE m.run = r.id AND m.arrived >= ?)
                  AND NOT EXISTS (SELECT FROM delivered_content c WHERE c.archive = r.archive AND c.hash IS NULL AND c.run = r.id AND c.created >= ?)""",
                row -> row.getLong(1), archive, limit, limit, limit));
    }

    /** No file can come into a run after its end. The lock stays until the end of the transaction. */
    private static void requireOpen(Connection connection, long archive, long run) throws SQLException {
        lockForFile(connection, archive);
        var status = Sql.query(connection, "SELECT status FROM delivery_run WHERE id = ? FOR SHARE", row -> row.getString(1), run).stream().findFirst().orElse(null);
        if (!Status.OPEN.name().equals(status)) {
            throw new VersionException(Code.EXISTS, status == null ? "Somebody deleted this import." : "This import has an end. Start a new one for more files.");
        }
    }

    private static void lock(Connection connection, int kind, long archive, String key) throws SQLException {
        Sql.query(connection, "SELECT pg_advisory_xact_lock(?, hashtext(?))", row -> null, kind, archive + "|" + key);
    }

    void addDamaged(long archive, long run, String file, String message) {
        database.write(connection -> {
            requireOpen(connection, archive, run);
            return addFile(connection, run, file, null, Result.DAMAGED, message, Instant.now());
        });
    }

    private static int addFile(Connection connection, long run, String file, Long model, Result result, String message, Instant arrived) throws SQLException {
        // A client can send the same file again after an error of the connection.
        return Sql.update(connection, """
                INSERT INTO delivery_run_model (run, file, model, result, message, arrived) VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT (run, file, model) DO UPDATE SET received = delivery_run_model.received + 1""", run, file, model, result.name(), message, arrived);
    }

    /**
     * Put a complete file into a run. Another server can receive the same file at the same time.
     *
     * @param permission for a file that the archive has for a different authority
     */
    // [impl->dsn~archive-contents~1]
    FileResult add(long archive, long run, ReceivedFile file, Writing permission) {
        return database.write(connection -> {
            requireOpen(connection, archive, run);
            var hash = HexFormat.of().formatHex(file.hash());
            lock(connection, HASH_LOCK, archive, hash);
            var present = Contents.find(connection, archive, file.hash()).map(Contents.Content::id).orElse(null);
            if (present != null && file.content() != null) {
                Sql.update(connection, "DELETE FROM delivered_content WHERE id = ?", file.content());
            } else if (present == null && file.content() == null) {
                throw new VersionException(Code.BUSY, "Somebody deleted the same file at this time. Send the file again.");
            } else if (present == null) {
                Contents.complete(connection, file.content(), file.hash(), file.size(), file.stored());
            }
            return addModel(connection, archive, run, file, present == null ? file.content() : present, permission);
        });
    }

    private static FileResult addModel(Connection connection, long archive, long run, ReceivedFile file, long content, Writing permission) throws SQLException {
        var header = file.header();
        // A damaged file must not prevent the correct file with this identifier.
        var identifier = file.problem() != null ? null : header.identifier();
        if (identifier != null) {
            lock(connection, IDENTIFIER_LOCK, archive, identifier);
        }
        var name = file.name() != null ? file.name() : header != null && header.identifier() != null ? header.identifier() : "file.xml";
        record Known(long id, String status, String problem, String authority, String profile) {
        }
        var known = Sql.query(connection, "SELECT id, status, problem, authority, profile FROM delivered_model WHERE archive = ? AND identifier IS NOT DISTINCT FROM ? AND content = ? FOR UPDATE",
                row -> new Known(row.getLong(1), row.getString(2), row.getString(3), row.getString(4), row.getString(5)), archive, identifier, content).stream().findFirst().orElse(null);
        var authority = file.authority();
        var profile = file.profile();
        long id;
        Result result;
        String message;
        if (known != null) {
            id = known.id;
            result = known.status.equals("RECEIVED") ? Result.KNOWN : Result.valueOf(known.status);
            message = known.problem;
            profile = known.profile;
            if (known.authority == null && authority != null) {
                // The first upload did not tell the authority.
                Sql.update(connection, "UPDATE delivered_model SET authority = ? WHERE id = ?", authority, id);
            } else if (known.authority != null && !known.authority.equals(authority)) {
                permission.require(null, List.of());
                authority = known.authority;
                message = "The archive has this file for the authority of an earlier upload." + (message == null ? "" : " " + message);
            }
        } else {
            boolean isOther = identifier != null
                    && !Sql.query(connection, "SELECT id FROM delivered_model WHERE archive = ? AND identifier = ? LIMIT 1", row -> row.getLong(1), archive, identifier).isEmpty();
            result = identifier == null ? Result.UNREADABLE : isOther ? Result.CONFLICT : Result.NEW;
            message = identifier == null ? file.problem() : isOther ? "The archive had this identifier with other content before. It keeps the two files." : null;
            id = insert(connection, archive, file, identifier, content, result == Result.NEW ? "RECEIVED" : result.name(), message);
        }
        addFile(connection, run, name, id, result, message, file.arrived());
        return new FileResult(name, result, id, identifier, authority, profile, message);
    }

    private static long insert(Connection connection, long archive, ReceivedFile file, String identifier, long content, String status, String problem) throws SQLException {
        var header = file.header();
        return Sql.query(connection, """
                INSERT INTO delivered_model (archive, content, status, problem, identifier, unreadable_identifier, is_difference, authority, profile, profiles, valid_from, valid_to, created, version,
                                             depends_on, supersedes, header, arrived)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::json, ?) RETURNING id""", row -> row.getLong(1),
                archive, content, status, problem, identifier, header == null || identifier != null ? null : header.identifier(), header != null && header.isDifference(), file.authority(), file.profile(),
                array(header == null ? List.of() : header.profiles()), header == null ? null : header.start(), header == null ? null : header.end(),
                header == null ? null : header.created(), header == null ? null : header.version(), array(header == null ? List.of() : header.dependsOn()),
                array(header == null ? List.of() : header.supersedes()), header == null ? null : JsonMapper.shared().writeValueAsString(header.statements()), file.arrived()).getFirst();
    }

    private static String[] array(List<String> texts) {
        return texts.toArray(String[]::new);
    }

    /**
     * Close a run. Only a complete run gets sets. But its files can complete the sets of other runs in all cases.
     *
     * @param error why the run failed, or null
     * @param files the number of files that the client sent, or null
     */
    void end(DeliveryArchive archive, long run, String error, Integer files) {
        var needed = error == null ? Status.COMPLETE : Status.FAILED;
        database.write(connection -> {
            lockForEnd(connection, archive.id());
            var status = Sql.query(connection, "SELECT status FROM delivery_run WHERE id = ? FOR UPDATE", row -> Status.valueOf(row.getString(1)), run).stream().findFirst()
                    .orElseThrow(() -> new VersionException(Code.NOT_FOUND, "Somebody deleted this import."));
            if (status == needed) {
                // The client did not get the first answer.
                return null;
            }
            if (status != Status.OPEN) {
                throw new VersionException(Code.EXISTS, "This import has the status " + status + ". Start a new one.");
            }
            if (files != null) {
                requireNumber(connection, run, files);
            }
            Sql.update(connection, "UPDATE delivery_run SET status = ?, ended = ?, error = ? WHERE id = ?", needed.name(), Instant.now(), error, run);
            Sql.update(connection, "DELETE FROM delivered_content WHERE archive = ? AND hash IS NULL AND run = ?", archive.id(), run);
            sets.close(connection, archive, run, needed == Status.COMPLETE);
            return null;
        });
    }

    /**
     * A client can send a file again after an error, and different files can be equal. Nobody can distinguish these cases. Thus each number between
     * the different files and all received files is correct.
     */
    private static void requireNumber(Connection connection, long run, int files) throws SQLException {
        var numbers = Sql.query(connection, """
                SELECT count(DISTINCT coalesce(m.identifier, m.unreadable_identifier, f.file)), coalesce(sum(f.received), 0)
                FROM delivery_run_model f JOIN delivered_model m ON m.id = f.model WHERE f.run = ?""", row -> new long[]{row.getLong(1), row.getLong(2)}, run).getFirst();
        if (files < numbers[0] || files > numbers[1]) {
            var present = numbers[0] == numbers[1] ? numbers[0] + " files" : "from " + numbers[0] + " to " + numbers[1] + " files";
            throw new VersionException(Code.INVALID, "The import has " + present + ", and not " + files + ". It stays open. Send the missing files again.");
        }
    }

    /** Examine the permission of the user for each file of an import. */
    void requirePermission(long run, Writing permission) {
        database.read(connection -> {
            requirePermission(connection, run, permission);
            return null;
        });
    }

    private static void requirePermission(Connection connection, long run, Writing permission) throws SQLException {
        Sql.query(connection, "SELECT DISTINCT m.authority, m.profiles FROM delivery_run_model f LEFT JOIN delivered_model m ON m.id = f.model WHERE f.run = ?", row -> {
            permission.require(row.getString(1), row.getArray(2) == null ? List.of() : Sql.texts(row, "profiles"));
            return null;
        }, run);
    }

    /** Delete an import with all data that no other import needs. */
    // [impl->dsn~archive-deletion~1]
    Runs.Deleted delete(DeliveryArchive archive, long run, Writing permission) {
        return database.write(connection -> {
            lockForDeletion(connection, archive.id());
            requirePermission(connection, run, permission);
            // An earlier deletion can have left the base of a difference model without its import.
            var candidates = Sql.query(connection, """
                    WITH RECURSIVE c AS (SELECT model FROM delivery_run_model WHERE run = ? AND model IS NOT NULL
                      UNION SELECT m.model FROM delivery_run_set s JOIN delivered_set_model m USING (delivered_set) WHERE s.run = ?
                    ), chain AS (SELECT model FROM c UNION SELECT b.id FROM chain JOIN delivered_model d ON d.id = chain.model AND d.is_difference
                      JOIN delivered_model b ON b.archive = d.archive AND b.identifier = ANY(d.supersedes)
                    ) SELECT model FROM chain""", row -> row.getLong(1), run, run);
            var before = Sql.query(connection, "SELECT delivered_set FROM delivery_run_set WHERE run = ?", row -> row.getLong(1), run);
            int deletedSets = Sql.update(connection, """
                    DELETE FROM delivered_set s USING delivery_run_set r WHERE r.run = ? AND r.delivered_set = s.id
                      AND NOT EXISTS (SELECT FROM delivery_run_set o WHERE o.delivered_set = s.id AND o.run <> r.run)""", run);
            Sql.update(connection, "DELETE FROM delivered_content WHERE archive = ? AND hash IS NULL AND run = ?", archive.id(), run);
            if (Sql.update(connection, "DELETE FROM delivery_run WHERE id = ?", run) == 0) {
                throw new VersionException(Code.NOT_FOUND, "Somebody deleted this import before.");
            }
            SetBuilder.examineCertainty(connection, before);
            var models = unused(connection, archive.id(), candidates);
            var changed = Sql.query(connection, "DELETE FROM delivered_set_model WHERE model = ANY(?) RETURNING delivered_set", row -> row.getLong(1),
                    (Object) models.toArray(Long[]::new)).stream().distinct().toList();
            var removed = deleteModels(connection, models);
            long[] contents = deleteContents(connection, removed.contents());
            sets.afterDeletion(connection, archive, removed.names(), changed);
            return new Runs.Deleted(deletedSets, models.size(), (int) contents[0], contents[1]);
        });
    }

    /** The models that no import, no set, and no difference model needs. A set with a conflict does not count, because this deletion can solve the conflict. */
    private static List<Long> unused(Connection connection, long archive, List<Long> candidates) throws SQLException {
        var result = new HashSet<>(Sql.query(connection, """
                SELECT c.id FROM unnest(?::bigint[]) c(id) WHERE NOT EXISTS (SELECT FROM delivery_run_model r WHERE r.model = c.id)
                  AND NOT EXISTS (SELECT FROM delivered_set_model x JOIN delivered_set s ON s.id = x.delivered_set WHERE x.model = c.id AND s.status <> 'CONFLICT')""", row -> row.getLong(1), (Object) candidates.toArray(Long[]::new)));
        // A difference model that stays needs its base, and this base can be a difference model also. If the archive has this identifier two times,
        // the other model is sufficient. Otherwise nobody could solve a conflict.
        while (true) {
            var needed = Sql.query(connection, """
                    SELECT m.id FROM delivered_model m WHERE m.id = ANY(?) AND m.identifier IS NOT NULL AND EXISTS (
                      SELECT FROM delivered_model d WHERE d.is_difference AND d.archive = ? AND d.supersedes @> ARRAY[m.identifier] AND d.id <> ALL(?))
                      AND NOT EXISTS (SELECT FROM delivered_model o WHERE o.archive = m.archive AND o.identifier = m.identifier AND o.id <> ALL(?))""",
                    row -> row.getLong(1), result.toArray(Long[]::new), archive, result.toArray(Long[]::new), result.toArray(Long[]::new));
            if (needed.isEmpty()) {
                return List.copyOf(result);
            }
            needed.forEach(result::remove);
        }
    }

    private record Removed(List<String> names, List<Long> contents) {
    }

    private static Removed deleteModels(Connection connection, List<Long> models) throws SQLException {
        var names = new ArrayList<String>();
        var contents = Sql.query(connection, "DELETE FROM delivered_model WHERE id = ANY(?) RETURNING identifier, content", row -> {
            if (row.getString(1) != null) {
                names.add(row.getString(1));
            }
            return row.getLong(2);
        }, (Object) models.toArray(Long[]::new));
        return new Removed(names, contents);
    }

    /** Delete the bytes. A base stays while a different file needs it, also if its own model does not exist any more. */
    private static long[] deleteContents(Connection connection, List<Long> candidates) throws SQLException {
        var result = new long[2];
        for (var next = candidates; !next.isEmpty(); ) {
            next = Sql.query(connection, """
                    DELETE FROM delivered_content c WHERE c.id = ANY(?) AND NOT EXISTS (SELECT FROM delivered_model m WHERE m.content = c.id)
                      AND NOT EXISTS (SELECT FROM delivered_content d WHERE d.base = c.id) RETURNING base, stored""", row -> {
                result[0]++;
                result[1] += row.getLong(2);
                return row.getObject(1, Long.class);
            }, (Object) next.toArray(Long[]::new)).stream().filter(Objects::nonNull).distinct().toList();
        }
        return result;
    }
}
