package io.github.arnebdt.cimnemom.nmm.delivery;

import io.github.arnebdt.cimnemom.data.Database;
import io.github.arnebdt.cimnemom.data.Sql;
import io.github.arnebdt.cimnemom.nmm.delivery.Overviews.Item;
import io.github.arnebdt.cimnemom.nmm.delivery.Runs.Model;
import io.github.arnebdt.cimnemom.nmm.delivery.Runs.Run;
import io.github.arnebdt.cimnemom.nmm.delivery.Runs.Status;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import tools.jackson.databind.json.JsonMapper;

/** Reads runs, sets and files. Each answer contains only the data that the user can read. */
// [impl->dsn~archive-lists~1]
final class DeliveryQueries {

    private static final int ROWS = 10_000;
    private static final String MODEL = """
            m.id, m.identifier, m.authority, m.profile, m.profiles, m.is_difference, m.valid_from, m.valid_to, m.created, m.version, m.arrived,
            coalesce(m.arrived > m.valid_from, false) AS is_late, m.status, m.problem, c.size""";

    private final Database database;
    private final Set<String> structuralProfiles;

    DeliveryQueries(Database database, List<String> structuralProfiles) {
        this.database = database;
        this.structuralProfiles = Set.copyOf(structuralProfiles);
    }

    private static Model model(ResultSet row, String file) throws SQLException {
        return new Model(row.getLong("id"), row.getString("identifier"), row.getString("authority"), row.getString("profile"), Sql.texts(row, "profiles"),
                row.getBoolean("is_difference"), Sql.time(row, "valid_from"), Sql.time(row, "valid_to"), Sql.time(row, "created"), row.getString("version"), Sql.time(row, "arrived"),
                row.getBoolean("is_late"), row.getString("status"), row.getString("problem"), row.getLong("size"), file);
    }

    /** The numbers of one run and one kind of data. */
    private record Part(String authority, List<String> profiles, String result, int files, long bytes, Instant first, Instant last) {
    }

    private record SetPart(String authority, String status, List<String> profiles, int sets) {
    }

    /**
     * The runs from new to old.
     *
     * @param before the start of the last run of the previous answer, or null
     */
    List<Run> runs(DeliveryArchive archive, Instant before, int limit, Reading reading) {
        return runs(archive, before, null, limit, reading);
    }

    private List<Run> runs(DeliveryArchive archive, Instant before, UUID id, int limit, Reading reading) {
        return database.read(connection -> {
            var numbers = new TreeMap<Long, Run>(Comparator.reverseOrder());
            Sql.query(connection, """
                    SELECT r.* FROM delivery_run r WHERE r.archive = ? AND r.started < coalesce(?::timestamptz, 'infinity') AND (?::uuid IS NULL OR r.public_id = ?)
                    ORDER BY r.started DESC, r.id DESC LIMIT ?""",
                    row -> numbers.put(row.getLong("id"), new Run(row.getObject("public_id", UUID.class), row.getString("author"), row.getString("process"),
                            Status.valueOf(row.getString("status")), Sql.time(row, "started"), Sql.time(row, "ended"), row.getString("error"), null, 0, null, null, null)),
                    archive.id(), before, id, id, limit);
            var ids = numbers.keySet().toArray(Long[]::new);
            var files = new HashMap<Long, List<Part>>();
            Sql.query(connection, """
                    SELECT f.run, m.authority, m.profiles, f.result, count(*) AS files, coalesce(sum(c.size), 0) AS bytes, min(m.valid_from) AS first, max(m.valid_from) AS last
                    FROM delivery_run_model f LEFT JOIN delivered_model m ON m.id = f.model LEFT JOIN delivered_content c ON c.id = m.content
                    WHERE f.run = ANY(?) GROUP BY 1, 2, 3, 4""", row -> files.computeIfAbsent(row.getLong("run"), key -> new ArrayList<>()).add(new Part(row.getString("authority"),
                    profiles(row), row.getString("result"), row.getInt("files"), row.getLong("bytes"), Sql.time(row, "first"), Sql.time(row, "last"))), (Object) ids);
            var sets = new HashMap<Long, List<SetPart>>();
            Sql.query(connection, """
                    SELECT r.run, s.authority, s.status, s.profiles, count(*) AS sets FROM delivery_run_set r JOIN delivered_set s ON s.id = r.delivered_set
                    WHERE r.run = ANY(?) GROUP BY 1, 2, 3, 4""", row -> sets.computeIfAbsent(row.getLong("run"), key -> new ArrayList<>())
                    .add(new SetPart(row.getString("authority"), row.getString("status"), Sql.texts(row, "profiles"), row.getInt("sets"))), (Object) ids);
            var result = new ArrayList<Run>();
            numbers.forEach((number, run) -> visible(archive, run, files.getOrDefault(number, List.of()), sets.getOrDefault(number, List.of()), reading).ifPresent(result::add));
            return result;
        });
    }

    /** A damaged file has no row with its profiles. */
    private static List<String> profiles(ResultSet row) throws SQLException {
        return row.getArray("profiles") == null ? List.of() : Sql.texts(row, "profiles");
    }

    /** The numbers must not tell a user how much data of other authorities there is. */
    // [impl->dsn~archive-permissions~1]
    private Optional<Run> visible(DeliveryArchive archive, Run run, List<Part> files, List<SetPart> sets, Reading reading) {
        var own = files.stream().filter(part -> reading.canRead(part.authority, part.profiles)).toList();
        boolean isOwner = run.author().equals(reading.user());
        if (own.isEmpty() && !isOwner && !reading.canReadAll()) {
            return Optional.empty();
        }
        // The validity of the equipment often starts a long time before the import. Thus it does not tell the times of the import.
        var timed = own.stream().filter(part -> !structuralProfiles.containsAll(part.profiles) && part.first != null).toList();
        var times = timed.isEmpty() ? own : timed;
        return Optional.of(new Run(run.id(), run.author(), run.process(), run.status(), run.started(), run.ended(), isOwner || reading.canReadAll() ? run.error() : null,
                own.stream().collect(Collectors.toMap(Part::result, Part::files, Integer::sum, TreeMap::new)), own.stream().mapToLong(Part::bytes).sum(),
                times.stream().map(Part::first).filter(Objects::nonNull).min(Comparator.naturalOrder()).orElse(null),
                times.stream().map(Part::last).filter(Objects::nonNull).max(Comparator.naturalOrder()).orElse(null),
                sets.stream().filter(part -> canSee(archive, part.authority, part.profiles, reading))
                        .collect(Collectors.toMap(SetPart::status, SetPart::sets, Integer::sum, TreeMap::new))));
    }

    /** A user who can read one of the profiles of an authority can see that a set exists. */
    // [impl->dsn~archive-permissions~1]
    private static boolean canSee(DeliveryArchive archive, String authority, List<String> profiles, Reading reading) {
        return Stream.concat(archive.profiles().stream(), profiles.stream()).distinct().anyMatch(profile -> reading.canRead(authority, List.of(profile)));
    }

    /** One run with the files that the user can read. */
    Optional<Runs.Details> run(DeliveryArchive archive, UUID id, Reading reading) {
        return runs(archive, null, id, 1, reading).stream().findFirst().map(run -> {
            var files = database.read(connection -> Sql.query(connection, "SELECT f.file, f.result, concat_ws(' ', f.message, f.note) AS message, f.arrived AS came, " + MODEL + """
                     FROM delivery_run r JOIN delivery_run_model f ON f.run = r.id LEFT JOIN delivered_model m ON m.id = f.model LEFT JOIN delivered_content c ON c.id = m.content
                    WHERE r.public_id = ? ORDER BY f.file, m.id""", row -> {
                var model = row.getObject("id") == null ? null : model(row, null);
                var message = row.getString("message");
                return new Runs.File(row.getString("file"), FileResult.Result.valueOf(row.getString("result")), message.isEmpty() ? null : message, Sql.time(row, "came"), model);
            }, id));
            return new Runs.Details(run, otherTimes(id, reading), files.stream().filter(file -> file.model() == null ? reading.canReadAll() || run.author().equals(reading.user())
                    : canRead(file.model(), reading)).toList());
        });
    }

    private static boolean canRead(Model model, Reading reading) {
        return reading.canRead(model.authority(), model.profiles());
    }

    // [impl->dsn~archive-sets~1]
    private List<Runs.OtherTimes> otherTimes(UUID run, Reading reading) {
        return database.read(connection -> Sql.query(connection, """
                SELECT s.authority, o.profile, o.start, count(*) AS sets, min(lower(s.valid)) AS first, max(lower(s.valid)) AS last
                FROM delivery_run r JOIN delivery_run_set x ON x.run = r.id JOIN delivered_set s ON s.id = x.delivered_set
                  CROSS JOIN LATERAL json_to_recordset(s.other_times) AS o(profile text, start timestamptz)
                WHERE r.public_id = ? AND s.other_times IS NOT NULL GROUP BY 1, 2, 3 ORDER BY 1, 2, 3""", row -> new Runs.OtherTimes(row.getString("authority"), row.getString("profile"),
                Sql.time(row, "start"), row.getInt("sets"), Sql.time(row, "first"), Sql.time(row, "last")), run)).stream()
                .filter(item -> reading.canRead(item.authority(), List.of(item.profile()))).toList();
    }

    /** A file with its name in the first run that contains it. */
    Optional<Model> model(DeliveryArchive archive, long id, Reading reading) {
        return database.read(connection -> Sql.query(connection, "SELECT " + MODEL + """
                , (SELECT f.file FROM delivery_run_model f WHERE f.model = m.id ORDER BY f.run LIMIT 1) AS file
                FROM delivered_model m JOIN delivered_content c ON c.id = m.content WHERE m.archive = ? AND m.id = ?""", row -> model(row, row.getString("file")), archive.id(), id))
                .stream().filter(model -> canRead(model, reading)).findFirst();
    }

    Contents.Content content(long model) {
        return database.read(connection -> Contents.find(connection, Sql.query(connection, "SELECT content FROM delivered_model WHERE id = ?", row -> row.getLong(1), model)
                .stream().findFirst().orElse(-1L))).orElse(null);
    }

    /** One set with the columns that the choice of the newest set needs. */
    private record Row(Item item, String authority, String reason, List<String> missingModels, List<String> missingProfiles, List<String> profiles, List<UUID> runs,
                       List<Long> chosen, List<Sets.OtherTime> otherTimes) {
    }

    /**
     * The sets that apply to some time of a period.
     *
     * @param authority the authority, or null for all
     */
    // [impl->dsn~archive-newest~1]
    List<Sets.Set> sets(DeliveryArchive archive, Instant from, Instant to, String authority, int limit, Reading reading) {
        return database.read(connection -> {
            var rows = Sql.query(connection, """
                    SELECT s.*, lower(s.valid) AS first, upper(s.valid) AS last, array(SELECT r.public_id::text FROM delivery_run_set x JOIN delivery_run r ON r.id = x.run
                      WHERE x.delivered_set = s.id ORDER BY r.id) AS runs
                    FROM delivered_set s WHERE s.archive = ? AND s.valid && tstzrange(?, ?) AND (?::text IS NULL OR s.authority = ?)
                    ORDER BY s.authority, lower(s.valid), s.created DESC, coalesce(s.completed, s.made) DESC, s.id DESC LIMIT ?""", DeliveryQueries::row,
                    archive.id(), from, to, authority, authority, limit + 1L);
            if (rows.size() > limit) {
                throw new VersionException(Code.TOO_LARGE,
                        "The period has more than " + limit + " sets. Use a shorter period or only one authority (setting nmm.archive.max-sets).");
            }
            var visible = rows.stream().filter(row -> canSee(archive, row.authority, row.profiles, reading)).toList();
            var models = new HashMap<Long, List<Model>>();
            var ids = visible.stream().map(row -> row.item.id()).toArray(Long[]::new);
            Sql.query(connection, "SELECT x.delivered_set, " + MODEL + """
                    , (SELECT f.file FROM delivery_run_model f WHERE f.model = m.id ORDER BY f.run LIMIT 1) AS file
                     FROM delivered_set_model x JOIN delivered_model m ON m.id = x.model JOIN delivered_content c ON c.id = m.content
                    WHERE x.delivered_set = ANY(?) ORDER BY m.profile, m.is_difference, m.id""", row -> models.computeIfAbsent(row.getLong("delivered_set"), key -> new ArrayList<>())
                    .add(model(row, row.getString("file"))), (Object) ids);
            var imports = new HashMap<Long, List<Sets.Import>>();
            Sql.query(connection, """
                    SELECT x.delivered_set, r.public_id, r.started, r.author, r.process FROM delivery_run_set x JOIN delivery_run r ON r.id = x.run
                    WHERE x.delivered_set = ANY(?) ORDER BY r.id""", row -> imports.computeIfAbsent(row.getLong("delivered_set"), key -> new ArrayList<>())
                    .add(new Sets.Import(row.getObject("public_id", UUID.class), Sql.time(row, "started"), row.getString("author"), row.getString("process"))), (Object) ids);
            var authorities = visible.stream().collect(Collectors.groupingBy(Row::authority, Collectors.mapping(Row::item, Collectors.toList())));
            return visible.stream().map(row -> set(row, models.getOrDefault(row.item.id(), List.of()), imports.getOrDefault(row.item.id(), List.of()), authorities.get(row.authority), from, reading)).toList();
        });
    }

    private static Row row(ResultSet row) throws SQLException {
        return new Row(item(row), row.getString("authority"), row.getString("reason"), Sql.texts(row, "missing_models"), Sql.texts(row, "missing_profiles"), Sql.texts(row, "profiles"),
                Sql.texts(row, "runs").stream().map(UUID::fromString).toList(), List.of((Long[]) row.getArray("chosen").getArray()), otherTimes(row));
    }

    private static List<Sets.OtherTime> otherTimes(ResultSet row) throws SQLException {
        var text = row.getString("other_times");
        return text == null ? List.of() : List.of(JsonMapper.shared().readValue(text, Sets.OtherTime[].class));
    }

    private static Item item(ResultSet row) throws SQLException {
        return new Item(row.getLong("id"), Sql.time(row, "first"), Sql.time(row, "last"), row.getString("status"), Sql.time(row, "created"), Sql.time(row, "made"),
                Sql.time(row, "completed"), row.getString("other_times") != null);
    }

    private static Sets.Set set(Row row, List<Model> all, List<Sets.Import> imports, List<Item> others, Instant from, Reading reading) {
        var item = row.item;
        var start = item.start().isBefore(from) ? from : item.start();
        var choice = Overviews.choice(others, start);
        var models = all.stream().filter(model -> canRead(model, reading)).toList();
        // A missing identifier has no profile. Thus only a user who can read all data gets it.
        boolean isLimited = models.size() < all.size() || !row.missingModels.isEmpty() && !reading.canReadAll();
        var chosen = models.stream().map(Model::id).filter(row.chosen::contains).toList();
        return new Sets.Set(item.id(), row.authority, item.start(), item.end(), item.status(), isLimited ? null : row.reason, item.created(), item.completed(),
                item.equals(choice.usable()), item.equals(choice.usable()) && choice.isOlder(), isLimited ? List.of() : row.missingModels, row.missingProfiles, isLimited, row.runs,
                // A user who can see no file of an import does not see the import.
                chosen.isEmpty() && !reading.canReadAll() ? List.of() : imports, chosen,
                row.otherTimes.stream().filter(time -> reading.canRead(row.authority, List.of(time.profile()))).toList(), models);
    }

    /**
     * The states of all authorities and times.
     *
     * @param authority the authority, or null for all
     */
    // [impl->dsn~archive-overview~1]
    Sets.Overview overview(DeliveryArchive archive, Instant from, Duration step, int times, String authority, Reading reading) {
        var to = from.plus(step.multipliedBy(times));
        // An authority without a set in this period also has a row. The index gives the names without reading all sets.
        var names = database.read(connection -> Sql.query(connection, """
                WITH RECURSIVE a AS ((SELECT min(authority) AS name FROM delivered_set WHERE archive = ?)
                  UNION ALL SELECT (SELECT min(s.authority) FROM delivered_set s WHERE s.archive = ? AND s.authority > a.name) FROM a WHERE a.name IS NOT NULL)
                SELECT name FROM a WHERE name IS NOT NULL""", row -> row.getString(1), archive.id(), archive.id()));
        var result = new TreeMap<String, Sets.Row>();
        names.stream().filter(name -> (authority == null || authority.equals(name)) && canSee(archive, name, List.of(), reading))
                .forEach(name -> result.put(name, Overviews.row(name, List.of(), from, step, times)));
        // Many imports overlap. Thus only the sets of one authority are in the memory.
        database.write(connection -> {
            try (var statement = connection.prepareStatement("""
                    SELECT id, authority, lower(valid) AS first, upper(valid) AS last, status, created, made, completed, other_times FROM delivered_set
                    WHERE archive = ? AND valid && tstzrange(?, ?) AND (?::text IS NULL OR authority = ?) ORDER BY authority""")) {
                statement.setFetchSize(ROWS);
                statement.setLong(1, archive.id());
                statement.setObject(2, from.atOffset(ZoneOffset.UTC));
                statement.setObject(3, to.atOffset(ZoneOffset.UTC));
                statement.setString(4, authority);
                statement.setString(5, authority);
                try (var rows = statement.executeQuery()) {
                    String present = null;
                    var items = new ArrayList<Item>();
                    while (rows.next()) {
                        var name = rows.getString("authority");
                        if (!name.equals(present)) {
                            put(result, present, items, from, step, times);
                            items.clear();
                            present = name;
                        }
                        items.add(item(rows));
                    }
                    put(result, present, items, from, step, times);
                }
            }
            return null;
        });
        return new Sets.Overview(from, to, step.toSeconds(), times, List.copyOf(result.values()));
    }

    /** Only the authorities that the user can see have a row. */
    private static void put(Map<String, Sets.Row> result, String authority, List<Item> items, Instant from, Duration step, int times) {
        if (authority != null) {
            result.computeIfPresent(authority, (name, empty) -> Overviews.row(name, items, from, step, times));
        }
    }
}
