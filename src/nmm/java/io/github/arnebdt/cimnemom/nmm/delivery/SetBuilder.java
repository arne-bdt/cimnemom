package io.github.arnebdt.cimnemom.nmm.delivery;

import io.github.arnebdt.cimnemom.data.Sql;
import io.github.arnebdt.cimnemom.nmm.delivery.SetRules.Result;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.stream.Stream;

/** Brings the {@link SetRules} and the tables together. All methods belong to the transaction of a change of a run. */
// [impl->dsn~archive-sets~1]
final class SetBuilder {

    private static final String COLUMNS = """
            SELECT id, identifier, is_difference, authority, profile, profiles, valid_from, valid_to, created, arrived, depends_on, supersedes FROM delivered_model
            WHERE archive = ? AND status <> 'UNREADABLE' AND\s""";
    private static final String NO_SET = "The file belongs to no set. Its header does not tell the authority, the profile or the time, or a newer file of this import applies to the same time.";

    private final Collection<String> structural;

    /** @param structural the profiles that belong to a set only if a different model names them */
    SetBuilder(Collection<String> structural) {
        this.structural = structural;
    }

    /** The models that some sets can need. */
    private static final class Models {
        private final Map<Long, DeliveredModel> numbers = new HashMap<>();
        private final Map<String, DeliveredModel> identifiers = new HashMap<>();

        /** Read models, all models with the same identifiers, and all models that they need. */
        void load(Connection connection, long archive, Long... models) throws SQLException {
            var first = Sql.query(connection, COLUMNS + "id = ANY(?)", Models::model, archive, models);
            var next = new HashSet<String>();
            first.forEach(model -> next.add(model.identifier()));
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
            return new DeliveredModel(row.getLong("id"), row.getString("identifier"), row.getBoolean("is_difference"), row.getString("authority"), row.getString("profile"),
                    Sql.texts(row, "profiles"), Sql.time(row, "valid_from"), Sql.time(row, "valid_to"),
                    // A sender with an incorrect clock must not be the newest one for a long time.
                    created == null || created.isAfter(arrived) ? arrived : created, false, Sql.texts(row, "depends_on"), Sql.texts(row, "supersedes"));
        }
    }

    /**
     * Do the work at the end of a run.
     *
     * @param isComplete true if the run gets sets
     */
    void close(Connection connection, DeliveryArchive archive, long run, boolean isComplete) throws SQLException {
        var own = Sql.query(connection, "SELECT DISTINCT model FROM delivery_run_model WHERE run = ? AND model IS NOT NULL", row -> row.getLong(1), run);
        var models = new Models();
        models.load(connection, archive.id(), own.toArray(Long[]::new));
        if (isComplete) {
            make(connection, archive, run, own, models);
        }
        var arrived = own.stream().map(models.numbers::get).filter(Objects::nonNull).map(DeliveredModel::identifier).distinct().toArray(String[]::new);
        if (arrived.length > 0) {
            examineAgain(connection, archive, Sql.query(connection, "SELECT id FROM delivered_set WHERE archive = ? AND status = 'INCOMPLETE' AND missing_models && ?::text[]",
                    row -> row.getLong(1), archive.id(), arrived));
        }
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

    private void make(Connection connection, DeliveryArchive archive, long run, List<Long> own, Models models) throws SQLException {
        var rules = new SetRules(structural, models.identifiers);
        var delivered = own.stream().map(models.numbers::get).filter(Objects::nonNull).toList();
        var used = new HashSet<Long>();
        var present = new ArrayList<Object[]>();
        var results = new HashMap<Long, Result>();
        for (var draft : rules.drafts(delivered, archive.longestSet())) {
            draft.chosen().forEach(model -> used.add(model.id()));
            var chosen = draft.chosen().stream().map(DeliveredModel::id).toArray(Long[]::new);
            // The same files can come again, for example from a second server. Then the runs have the same set.
            var set = Sql.query(connection, """
                    INSERT INTO delivered_set (archive, authority, valid, chosen, status, missing_models, missing_profiles, profiles, created)
                    VALUES (?, ?, tstzrange(?, ?), ?, 'INCOMPLETE', '{}', '{}', '{}', ?)
                    ON CONFLICT (archive, authority, valid, chosen) DO UPDATE SET authority = excluded.authority RETURNING id, status""",
                    row -> Map.entry(row.getLong(1), row.getString(2)), archive.id(), draft.authority(), draft.start(), draft.end(), chosen, draft.created()).getFirst();
            present.add(new Object[]{run, set.getKey()});
            if (!set.getValue().equals(SetRules.Status.COMPLETE.name())) {
                results.put(set.getKey(), rules.examine(draft.chosen(), archive.profiles()));
            }
        }
        Sql.batch(connection, "INSERT INTO delivery_run_set (run, delivered_set) VALUES (?, ?)", present);
        write(connection, results);
        // A client must see that a file has no effect.
        var ignored = delivered.stream().map(rules::complete).filter(model -> !used.contains(model.id()) && (model.profile() == null || !structural.contains(model.profile())))
                .map(DeliveredModel::id).toArray(Long[]::new);
        Sql.update(connection, "UPDATE delivery_run_model SET message = concat_ws(' ', message, ?::text) WHERE run = ? AND model = ANY(?)", NO_SET, run, ignored);
    }

    private static void write(Connection connection, Map<Long, Result> results) throws SQLException {
        var now = Instant.now();
        Sql.batch(connection, "UPDATE delivered_set SET status = ?, reason = ?, missing_models = ?, missing_profiles = ?, profiles = ?, completed = ? WHERE id = ?",
                rows(results, (set, result) -> new Object[]{result.status().name(), result.reason(), array(result.missingModels()), array(result.missingProfiles()),
                        array(result.profiles()), result.status() == SetRules.Status.COMPLETE ? now : null, set}));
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
        var sets = Sql.query(connection, "SELECT id, chosen FROM delivered_set WHERE id = ANY(?)",
                row -> Map.entry(row.getLong(1), List.of((Long[]) row.getArray(2).getArray())), (Object) numbers.toArray(Long[]::new));
        var models = new Models();
        models.load(connection, archive.id(), sets.stream().flatMap(set -> set.getValue().stream()).distinct().toArray(Long[]::new));
        var rules = new SetRules(structural, models.identifiers);
        var results = new HashMap<Long, Result>();
        for (var set : sets) {
            results.put(set.getKey(), rules.examine(set.getValue().stream().map(models.numbers::get).map(rules::complete).toList(), archive.profiles()));
        }
        write(connection, results);
    }
}
