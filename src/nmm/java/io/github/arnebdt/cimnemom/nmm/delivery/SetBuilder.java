package io.github.arnebdt.cimnemom.nmm.delivery;

import io.github.arnebdt.cimnemom.data.Database.DatabaseException;
import io.github.arnebdt.cimnemom.data.Sql;
import io.github.arnebdt.cimnemom.nmm.delivery.SetRules.Result;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.BiFunction;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.json.JsonMapper;

/** Brings the {@link SetRules} and the tables together. All methods belong to the transaction of a change of a run. */
// [impl->dsn~archive-sets~1]
final class SetBuilder {

    private static final Logger LOG = LoggerFactory.getLogger(SetBuilder.class);
    private static final String COLUMNS = """
            SELECT id, coalesce(identifier, unreadable_identifier) AS identifier, is_difference, authority, profiles, valid_from, valid_to, created, version, arrived, status, depends_on,
              supersedes FROM delivered_model WHERE archive = ? AND\s""";
    private static final String NO_SET = "The file belongs to no set. Its header does not tell the authority, the profile or the time, or a newer file of this import applies to the same time.";
    private static final String MIXED = "The file belongs to no set, because only some of its profiles can start a set.";

    private final Collection<String> withoutOwnSet;
    private final int longestChain;
    private final Duration longestValidity;

    /**
     * @param withoutOwnSet   the profiles that belong to a set only if a different model names them
     * @param longestChain    the largest number of models in a chain of differences
     * @param longestValidity the longest period in a header that can be correct for one model
     */
    SetBuilder(Collection<String> withoutOwnSet, int longestChain, Duration longestValidity) {
        this.withoutOwnSet = withoutOwnSet;
        this.longestChain = longestChain;
        this.longestValidity = longestValidity;
    }

    private SetRules rules(Models models) {
        return new SetRules(withoutOwnSet, models.identifiers, longestChain);
    }

    /** The models that some sets can need. */
    private static final class Models {
        private final Map<Long, DeliveredModel> numbers = new HashMap<>();
        private final Map<String, DeliveredModel> identifiers = new HashMap<>();

        /** Read models, all models with the same identifiers, and all models that they need. */
        void load(Connection connection, long archive, Long... models) throws SQLException {
            var first = Sql.query(connection, COLUMNS + "id = ANY(?)", Models::model, archive, models);
            var next = new HashSet<String>();
            for (var model : first) {
                if (model.isReadable()) {
                    next.add(model.identifier());
                } else {
                    // Its identifier can belong to the correct file.
                    numbers.put(model.id(), model);
                    next.addAll(model.supersedes());
                }
            }
            while (!next.isEmpty()) {
                var groups = new HashMap<String, List<DeliveredModel>>();
                Sql.query(connection, COLUMNS + "identifier = ANY(?) ORDER BY id", Models::model, archive, next.toArray(String[]::new))
                        .forEach(model -> groups.computeIfAbsent(model.identifier(), key -> new ArrayList<>()).add(model));
                next.clear();
                for (var group : groups.values()) {
                    for (var model : group) {
                        var marked = group.size() == 1 ? model : model.withConflict();
                        numbers.put(model.id(), marked);
                        identifiers.putIfAbsent(model.identifier(), marked);
                    }
                }
                // One level of dependencies after the other. A missing model has no group, thus this ends.
                groups.values().stream().flatMap(List::stream).flatMap(model -> Stream.concat(model.dependsOn().stream(), model.supersedes().stream()))
                        .filter(identifier -> !identifiers.containsKey(identifier)).forEach(next::add);
            }
        }

        private static DeliveredModel model(ResultSet row) throws SQLException {
            var arrived = Sql.time(row, "arrived");
            var created = Sql.time(row, "created");
            return new DeliveredModel(row.getLong("id"), row.getString("identifier"), row.getBoolean("is_difference"), row.getString("authority"),
                    Sql.texts(row, "profiles"), Sql.time(row, "valid_from"), Sql.time(row, "valid_to"),
                    // A sender with an incorrect clock must not be the newest one for a long time.
                    created == null || created.isAfter(arrived) ? arrived : created, row.getString("version"), false, !row.getString("status").equals("UNREADABLE"),
                    Sql.texts(row, "depends_on"), Sql.texts(row, "supersedes"));
        }
    }

    private static List<Long> files(Connection connection, long run) throws SQLException {
        return Sql.query(connection, "SELECT DISTINCT model FROM delivery_run_model WHERE run = ? AND model IS NOT NULL", row -> row.getLong(1), run);
    }

    /**
     * Do the work at the end of a run.
     *
     * @param isComplete true if the run gets sets
     */
    void close(Connection connection, DeliveryArchive archive, long run, boolean isComplete) throws SQLException {
        var own = files(connection, run);
        var models = new Models();
        models.load(connection, archive.id(), own.toArray(Long[]::new));
        if (isComplete) {
            make(connection, archive, run, own, models);
        }
        var arrived = own.stream().map(models.numbers::get).filter(model -> model != null && model.isReadable()).map(DeliveredModel::identifier).distinct().toArray(String[]::new);
        if (arrived.length > 0) {
            // Only now, a difference model of an earlier import can tell its authority, its profile or its time.
            for (long waiting : Sql.query(connection, "SELECT id FROM delivery_run WHERE archive = ? AND id <> ? AND status = 'COMPLETE' AND waits_for && ?::text[] ORDER BY id",
                    row -> row.getLong(1), archive.id(), run, arrived)) {
                var files = files(connection, waiting);
                var needed = new Models();
                needed.load(connection, archive.id(), files.toArray(Long[]::new));
                make(connection, archive, waiting, files, needed);
            }
            examineAgain(connection, archive, Sql.query(connection, "SELECT id FROM delivered_set WHERE archive = ? AND status = 'INCOMPLETE' AND missing_models && ?::text[]",
                    row -> row.getLong(1), archive.id(), arrived));
        }
    }

    private interface Action {
        void run() throws SQLException;
    }

    /**
     * Do the work for one authority. An unexpected error must not stop the work for the others.
     *
     * @return false after an error. Then nothing changed for this authority.
     */
    private static boolean separately(Connection connection, String archive, String authority, Action action) throws SQLException {
        var before = connection.setSavepoint();
        try {
            action.run();
            connection.releaseSavepoint(before);
            return true;
        } catch (SQLException e) {
            if (!new DatabaseException(e).isAboutData()) {
                // The connection or the time limit. The client can send the end again.
                throw e;
            }
            LOG.error("The archive {} cannot make the sets of {}.", archive, authority, e);
        } catch (RuntimeException e) {
            LOG.error("The archive {} cannot make the sets of {}.", archive, authority, e);
        }
        connection.rollback(before);
        return false;
    }

    /**
     * A deletion can remove the reason of a conflict.
     *
     * @param identifiers the identifiers of the deleted models
     * @param sets        the sets that lost a model
     */
    // [impl->dsn~archive-deletion~1]
    void afterDeletion(Connection connection, DeliveryArchive archive, List<String> identifiers, List<Long> sets) throws SQLException {
        var names = identifiers.toArray(String[]::new);
        Sql.update(connection, """
                UPDATE delivered_model m SET status = 'RECEIVED', problem = NULL WHERE m.archive = ? AND m.identifier = ANY(?) AND m.status = 'CONFLICT'
                  AND NOT EXISTS (SELECT FROM delivered_model o WHERE o.archive = m.archive AND o.identifier = m.identifier AND o.id <> m.id)""", archive.id(), names);
        examineAgain(connection, archive, Sql.query(connection, """
                SELECT unnest(?::bigint[]) UNION SELECT s.id FROM delivered_model m JOIN delivered_set_model x ON x.model = m.id
                  JOIN delivered_set s ON s.id = x.delivered_set AND s.status = 'CONFLICT' WHERE m.archive = ? AND m.identifier = ANY(?)""",
                row -> row.getLong(1), sets.toArray(Long[]::new), archive.id(), names));
    }

    /** Make the sets of a run, or make them again. */
    private void make(Connection connection, DeliveryArchive archive, long run, List<Long> own, Models models) throws SQLException {
        var rules = rules(models);
        var delivered = own.stream().map(models.numbers::get).filter(Objects::nonNull).toList();
        boolean isDamaged = !Sql.query(connection, "SELECT 1 FROM delivery_run_model WHERE run = ? AND result = 'DAMAGED' LIMIT 1", row -> 1, run).isEmpty();
        var authorities = new TreeMap<String, SetRules.Authority>();
        rules.authorities(delivered, isDamaged).forEach(authority -> authorities.put(authority.name(), authority));
        var before = new TreeMap<String, List<Long>>();
        Sql.query(connection, "SELECT s.authority, s.id FROM delivery_run_set r JOIN delivered_set s ON s.id = r.delivered_set WHERE r.run = ?",
                row -> before.computeIfAbsent(row.getString(1), key -> new ArrayList<>()).add(row.getLong(2)), run);
        var used = new HashSet<Long>();
        var problems = new ArrayList<String>();
        for (var name : Stream.concat(authorities.keySet().stream(), before.keySet().stream()).distinct().sorted().toList()) {
            var authority = authorities.get(name);
            if (!separately(connection, archive.name(), name, () -> {
                var drafts = authority == null ? List.<SetRules.Draft>of() : SetRules.drafts(authority, archive.longestSet(), longestValidity);
                make(connection, archive, run, drafts, before.getOrDefault(name, List.of()), rules);
                drafts.forEach(draft -> draft.chosen().forEach(model -> used.add(model.id())));
            })) {
                problems.add(name);
            }
        }
        Sql.update(connection, "UPDATE delivery_run SET waits_for = ?, error = ? WHERE id = ?", delivered.stream().map(rules::waitsFor).flatMap(Optional::stream).distinct().toArray(String[]::new),
                problems.isEmpty() ? null : "The archive could not make the sets of these authorities, because of an internal error: " + String.join(", ", problems), run);
        // A client must see that a file has no effect.
        var ignored = delivered.stream().map(rules::complete).filter(model -> !used.contains(model.id())).toList();
        Sql.update(connection, "UPDATE delivery_run_model SET note = NULL WHERE run = ? AND note IS NOT NULL", run);
        note(connection, run, NO_SET, ignored.stream().filter(model -> !rules.startsNoSet(model)));
        note(connection, run, MIXED, ignored.stream().filter(rules::isMixed));
        // Nobody can see in the sets that such a file exists. The other files without a set have a newer file for the same time, or start no set.
        var readable = delivered.stream().filter(DeliveredModel::isReadable).map(DeliveredModel::identifier).collect(Collectors.toSet());
        var unknown = ignored.stream().filter(model -> rules.isMixed(model) || !rules.startsNoSet(model) && model.isIncomplete())
                .filter(model -> model.isReadable() || !readable.contains(model.identifier())).map(DeliveredModel::id).toArray(Long[]::new);
        Sql.update(connection, "UPDATE delivery_run_model SET is_unknown = result = 'DAMAGED' OR coalesce(model = ANY(?), false) WHERE run = ?", unknown, run);
    }

    private static void note(Connection connection, long run, String text, Stream<DeliveredModel> models) throws SQLException {
        // An unreadable file has its own message.
        Sql.update(connection, "UPDATE delivery_run_model SET note = ? WHERE run = ? AND model = ANY(?)", text, run,
                models.filter(DeliveredModel::isReadable).map(DeliveredModel::id).toArray(Long[]::new));
    }

    /** @param before the sets that the run has at this time for the same authority */
    private static void make(Connection connection, DeliveryArchive archive, long run, List<SetRules.Draft> drafts, List<Long> before, SetRules rules) throws SQLException {
        Sql.update(connection, "DELETE FROM delivery_run_set WHERE run = ? AND delivered_set = ANY(?)", run, before.toArray(Long[]::new));
        var now = Instant.now();
        var present = new ArrayList<Object[]>();
        var results = new HashMap<Long, Result>();
        for (var draft : drafts) {
            var chosen = draft.chosen().stream().map(DeliveredModel::id).toArray(Long[]::new);
            // The same files can come again, for example from a second server. Then the runs have the same set.
            var set = Sql.query(connection, """
                    INSERT INTO delivered_set (archive, authority, valid, chosen, chosen_hash, other_times, status, missing_models, missing_profiles, profiles, created, made)
                    VALUES (?, ?, tstzrange(?, ?), ?, ?, ?::json, 'INCOMPLETE', '{}', '{}', '{}', ?, ?)
                    ON CONFLICT (archive, authority, valid, chosen_hash) DO UPDATE SET authority = excluded.authority RETURNING id, status""",
                    row -> Map.entry(row.getLong(1), row.getString(2)), archive.id(), draft.authority(), draft.start(), draft.end(), chosen, hash(chosen, draft.otherTimes()),
                    draft.otherTimes().isEmpty() ? null : JsonMapper.shared().writeValueAsString(draft.otherTimes()), draft.created(), now).getFirst();
            present.add(new Object[]{run, set.getKey(), draft.isUncertain()});
            if (!set.getValue().equals(SetRules.Status.COMPLETE.name())) {
                results.put(set.getKey(), rules.examine(draft.chosen(), archive.profiles()));
            }
        }
        Sql.batch(connection, "INSERT INTO delivery_run_set (run, delivered_set, is_uncertain) VALUES (?, ?, ?)", present);
        write(connection, results);
        Sql.update(connection, "DELETE FROM delivered_set s WHERE s.id = ANY(?) AND NOT EXISTS (SELECT FROM delivery_run_set r WHERE r.delivered_set = s.id)",
                (Object) before.toArray(Long[]::new));
        examineCertainty(connection, Stream.concat(before.stream(), present.stream().map(row -> (Long) row[1])).toList());
    }

    /** The same files can come from a complete import and from an import with a damaged file. One complete import is sufficient. */
    static void examineCertainty(Connection connection, List<Long> sets) throws SQLException {
        Sql.update(connection, """
                UPDATE delivered_set s SET is_uncertain = NOT s.is_uncertain WHERE s.id = ANY(?)
                  AND s.is_uncertain = EXISTS (SELECT FROM delivery_run_set r WHERE r.delivered_set = s.id AND NOT r.is_uncertain)""", (Object) sets.toArray(Long[]::new));
    }

    /** An index cannot contain a long list. The same files can have different assumptions in two imports. */
    private static byte[] hash(Long[] models, List<Sets.OtherTime> otherTimes) {
        return BlockStream.sha256().digest((Arrays.toString(models) + otherTimes).getBytes(StandardCharsets.UTF_8));
    }

    private static void write(Connection connection, Map<Long, Result> results) throws SQLException {
        var now = Instant.now();
        Sql.batch(connection, "UPDATE delivered_set SET status = ?, reason = ?, missing_models = ?, missing_profiles = ?, profiles = ?, old_versions = ?, completed = ? WHERE id = ?",
                rows(results, (set, result) -> new Object[]{result.status().name(), result.reason(), array(result.missingModels()), array(result.missingProfiles()),
                        array(result.profiles()), array(result.oldVersions()), result.status() == SetRules.Status.COMPLETE ? now : null, set}));
        Sql.update(connection, "DELETE FROM delivered_set_model WHERE delivered_set = ANY(?)", (Object) results.keySet().toArray(Long[]::new));
        Sql.batch(connection, "INSERT INTO delivered_set_model (delivered_set, model) SELECT ?, unnest(?::bigint[])",
                rows(results, (set, result) -> new Object[]{set, result.members().toArray(Long[]::new)}));
    }

    private static List<Object[]> rows(Map<Long, Result> results, BiFunction<Long, Result, Object[]> row) {
        return results.entrySet().stream().map(entry -> row.apply(entry.getKey(), entry.getValue())).toList();
    }

    private static String[] array(List<String> texts) {
        return texts.toArray(String[]::new);
    }

    /** A complete set never changes. Thus a result that used it stays correct. */
    private void examineAgain(Connection connection, DeliveryArchive archive, List<Long> numbers) throws SQLException {
        if (numbers.isEmpty()) {
            return;
        }
        record Known(long id, String authority, List<Long> chosen) {
        }
        var sets = Sql.query(connection, "SELECT id, authority, chosen FROM delivered_set WHERE id = ANY(?)",
                row -> new Known(row.getLong(1), row.getString(2), List.of((Long[]) row.getArray(3).getArray())), (Object) numbers.toArray(Long[]::new));
        var models = new Models();
        models.load(connection, archive.id(), sets.stream().flatMap(set -> set.chosen().stream()).distinct().toArray(Long[]::new));
        var rules = rules(models);
        for (var group : sets.stream().collect(Collectors.groupingBy(Known::authority, TreeMap::new, Collectors.toList())).entrySet()) {
            separately(connection, archive.name(), group.getKey(), () -> {
                var results = new HashMap<Long, Result>();
                for (var set : group.getValue()) {
                    results.put(set.id(), rules.examine(set.chosen().stream().map(models.numbers::get).map(rules::complete).toList(), archive.profiles()));
                }
                write(connection, results);
            });
        }
    }
}
