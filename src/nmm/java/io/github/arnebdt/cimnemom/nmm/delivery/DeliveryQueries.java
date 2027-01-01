package io.github.arnebdt.cimnemom.nmm.delivery;

import io.github.arnebdt.cimnemom.data.Database;
import io.github.arnebdt.cimnemom.data.Sql;
import io.github.arnebdt.cimnemom.nmm.config.ArchiveLimits;
import io.github.arnebdt.cimnemom.nmm.delivery.Overviews.Age;
import io.github.arnebdt.cimnemom.nmm.delivery.Overviews.Item;
import io.github.arnebdt.cimnemom.nmm.delivery.Runs.Model;
import io.github.arnebdt.cimnemom.nmm.delivery.Runs.Run;
import io.github.arnebdt.cimnemom.nmm.delivery.Runs.Status;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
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
    private final Set<String> profilesWithoutOwnSet;
    private final Duration comparedPeriod;
    private final int maxNewerImports;

    DeliveryQueries(Database database, ArchiveLimits limits) {
        this.database = database;
        this.profilesWithoutOwnSet = Set.copyOf(limits.profilesWithoutOwnSet());
        this.comparedPeriod = limits.comparedPeriod();
        this.maxNewerImports = limits.maxNewerImports();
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

    /** The permissions are not in the database. Thus the service reads one part of the runs after the other, until the answer has the necessary length. */
    private List<Run> runs(DeliveryArchive archive, Instant before, UUID id, int limit, Reading reading) {
        return database.read(connection -> {
            var result = new ArrayList<Run>();
            var last = before;
            for (long number = 0; ; ) {
                var part = runs(connection, archive, last, number, id, limit);
                part.stream().map(run -> visible(archive, run.run, run.files, run.sets, reading)).flatMap(Optional::stream).limit(limit - result.size()).forEach(result::add);
                if (part.size() < limit || result.size() == limit) {
                    return result;
                }
                last = part.getLast().run.started();
                number = part.getLast().number;
            }
        });
    }

    private record RunPart(long number, Run run, List<Part> files, List<SetPart> sets) {
    }

    private static List<RunPart> runs(Connection connection, DeliveryArchive archive, Instant before, long last, UUID id, int limit) throws SQLException {
        var numbers = new LinkedHashMap<Long, Run>();
        Sql.query(connection, """
                SELECT r.* FROM delivery_run r WHERE r.archive = ? AND (r.started, r.id) < (coalesce(?::timestamptz, 'infinity'), ?) AND (?::uuid IS NULL OR r.public_id = ?)
                ORDER BY r.started DESC, r.id DESC LIMIT ?""",
                row -> numbers.put(row.getLong("id"), new Run(row.getObject("public_id", UUID.class), row.getString("author"), row.getString("process"),
                        Status.valueOf(row.getString("status")), Sql.time(row, "started"), Sql.time(row, "ended"), row.getString("error"), null, 0, null, null, null)),
                archive.id(), before, last, id, id, limit);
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
        return numbers.entrySet().stream().map(run -> new RunPart(run.getKey(), run.getValue(), files.getOrDefault(run.getKey(), List.of()), sets.getOrDefault(run.getKey(), List.of()))).toList();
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
        var timed = own.stream().filter(part -> !profilesWithoutOwnSet.containsAll(part.profiles) && part.first != null).toList();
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
    private record Row(Item item, String authority, String reason, List<String> missingModels, List<String> missingProfiles, List<String> profiles, List<String> oldVersions, List<UUID> runs,
                       List<Long> chosen, List<Sets.OtherTime> otherTimes) {
        private Row with(Item other) {
            return new Row(other, authority, reason, missingModels, missingProfiles, profiles, oldVersions, runs, chosen, otherTimes);
        }
    }

    /**
     * The usual distances of the authorities with sets in a period.
     *
     * @param authority the authority, or null for all
     */
    private Map<String, Distances> distances(Connection connection, DeliveryArchive archive, Instant from, Instant to, String authority) throws SQLException {
        var first = Sql.query(connection, "SELECT min(lower(valid)) AS first FROM delivered_set WHERE archive = ? AND valid && tstzrange(?, ?) AND (?::text IS NULL OR authority = ?)",
                row -> Optional.ofNullable(Sql.time(row, "first")), archive.id(), from, to, authority, authority).getFirst().orElse(null);
        if (first == null) {
            return Map.of();
        }
        var starts = new HashMap<String, List<Instant>>();
        var begin = Distances.from(first, comparedPeriod);
        // A set from before this period has no effect. Otherwise two requests could give different answers.
        Sql.query(connection, """
                SELECT authority, lower(valid) AS first FROM delivered_set WHERE archive = ? AND valid && tstzrange(?, ?) AND lower(valid) >= ? AND (?::text IS NULL OR authority = ?)
                GROUP BY 1, 2""", row -> starts.computeIfAbsent(row.getString("authority"), key -> new ArrayList<>()).add(Sql.time(row, "first")),
                archive.id(), begin, Distances.to(to, comparedPeriod), begin, authority, authority);
        var result = new HashMap<String, Distances>();
        starts.forEach((name, times) -> result.put(name, new Distances(times, comparedPeriod)));
        return result;
    }

    /**
     * The complete sets with a model that the archive also has with different content. It arrived after the archive made the set, because such a set
     * does not become complete.
     */
    private static Map<Long, List<OtherContent>> otherContents(Connection connection, DeliveryArchive archive, Instant from, Instant to, String authority) throws SQLException {
        var result = new HashMap<Long, List<OtherContent>>();
        Sql.query(connection, """
                SELECT DISTINCT s.id, m.identifier, m.authority, m.profiles FROM (SELECT DISTINCT identifier FROM delivered_model WHERE archive = ? AND status = 'CONFLICT') c
                  JOIN delivered_model m ON m.archive = ? AND m.identifier = c.identifier JOIN delivered_set_model x ON x.model = m.id
                  JOIN delivered_set s ON s.id = x.delivered_set AND s.status = 'COMPLETE' AND s.valid && tstzrange(?, ?)
                WHERE ?::text IS NULL OR s.authority = ? ORDER BY m.identifier""", row -> result.computeIfAbsent(row.getLong("id"), key -> new ArrayList<>())
                .add(new OtherContent(row.getString("identifier"), row.getString("authority"), Sql.texts(row, "profiles"))), archive.id(), archive.id(), from, to, authority, authority);
        return result;
    }

    private record OtherContent(String identifier, String authority, List<String> profiles) {
    }

    /**
     * Files of one authority and one profile that no set shows.
     *
     * @param created  the newest creation time in the files of the import, or null
     * @param hasError true if the archive could not make the sets of some authority
     */
    private record Unknown(Sets.Import run, Instant ended, Instant created, boolean hasError, String authority, List<String> profiles) {
        /** The imports do not always arrive in the sequence of their creation. Thus one of the two times is sufficient. */
        private boolean isNewerThan(Age age) {
            return ended.isAfter(age.made()) || created != null && created.isAfter(age.created());
        }

        private boolean isFor(String name) {
            return authority == null || name == null || authority.equals(name);
        }
    }

    /** The imports that contain such files, from new to old. A user who cannot see the file does not see that it exists. */
    // [impl->dsn~archive-permissions~1]
    private static List<Unknown> unknown(Connection connection, DeliveryArchive archive, Reading reading) throws SQLException {
        return Sql.query(connection, """
                WITH runs AS (SELECT run FROM delivery_run_model WHERE is_unknown UNION SELECT id FROM delivery_run WHERE archive = ? AND status = 'COMPLETE' AND error IS NOT NULL)
                SELECT DISTINCT r.id, r.public_id, r.started, r.author, r.process, r.ended, r.error IS NOT NULL AS has_error, m.authority, m.profiles,
                  (SELECT least(max(n.created), max(n.arrived)) FROM delivery_run_model a JOIN delivered_model n ON n.id = a.model WHERE a.run = r.id) AS created
                FROM runs JOIN delivery_run r ON r.id = runs.run LEFT JOIN delivery_run_model f ON f.run = r.id AND f.is_unknown LEFT JOIN delivered_model m ON m.id = f.model
                WHERE r.archive = ? AND r.status = 'COMPLETE' ORDER BY r.started DESC, r.id DESC""",
                row -> new Unknown(new Sets.Import(row.getObject("public_id", UUID.class), Sql.time(row, "started"), row.getString("author"), row.getString("process")),
                        Sql.time(row, "ended"), Sql.time(row, "created"), row.getBoolean("has_error"), row.getString("authority"), profiles(row)), archive.id(), archive.id()).stream()
                .filter(file -> file.run.author().equals(reading.user()) || reading.canReadAll() || !file.hasError && reading.canRead(file.authority, file.profiles)).toList();
    }

    private Sets.NewerImports newer(Stream<Unknown> files) {
        var imports = files.map(Unknown::run).distinct().toList();
        return imports.isEmpty() ? Sets.NewerImports.NONE : new Sets.NewerImports(imports.size(), imports.stream().limit(maxNewerImports).toList());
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
            var distances = distances(connection, archive, from, to, authority);
            var others = otherContents(connection, archive, from, to, authority);
            var visible = rows.stream().filter(row -> canSee(archive, row.authority, row.profiles, reading))
                    .map(row -> row.with(item(row.item, distances.get(row.authority), others.keySet()))).toList();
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
            var unknown = visible.isEmpty() ? List.<Unknown>of() : unknown(connection, archive, reading);
            return visible.stream().map(row -> set(row, models.getOrDefault(row.item.id(), List.of()), imports.getOrDefault(row.item.id(), List.of()), authorities.get(row.authority), from,
                    others.getOrDefault(row.item.id(), List.of()).stream().filter(other -> reading.canRead(other.authority, other.profiles)).map(OtherContent::identifier).distinct().toList(),
                    unknown, reading)).toList();
        });
    }

    private static Item item(Item item, Distances distances, Set<Long> others) {
        return item.with(distances == null ? item.end() : distances.usualEnd(item.start(), item.end()), others.contains(item.id()));
    }

    private static Row row(ResultSet row) throws SQLException {
        return new Row(item(row), row.getString("authority"), row.getString("reason"), Sql.texts(row, "missing_models"), Sql.texts(row, "missing_profiles"), Sql.texts(row, "profiles"), Sql.texts(row, "old_versions"),
                Sql.texts(row, "runs").stream().map(UUID::fromString).toList(), List.of((Long[]) row.getArray("chosen").getArray()), otherTimes(row));
    }

    private static List<Sets.OtherTime> otherTimes(ResultSet row) throws SQLException {
        var text = row.getString("other_times");
        return text == null ? List.of() : List.of(JsonMapper.shared().readValue(text, Sets.OtherTime[].class));
    }

    private static Item item(ResultSet row) throws SQLException {
        return new Item(row.getLong("id"), Sql.time(row, "first"), Sql.time(row, "last"), Sql.time(row, "last"), row.getString("status"), Sql.time(row, "created"), Sql.time(row, "made"),
                Sql.time(row, "completed"), row.getString("other_times") != null, !Sql.texts(row, "old_versions").isEmpty(), row.getBoolean("is_uncertain"), false);
    }

    private Sets.Set set(Row row, List<Model> all, List<Sets.Import> imports, List<Item> others, Instant from, List<String> otherContents, List<Unknown> unknown, Reading reading) {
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
                row.otherTimes.stream().filter(time -> reading.canRead(row.authority, List.of(time.profile()))).toList(), isLimited ? List.of() : row.oldVersions, item.assumedFrom(), otherContents,
                item.equals(choice.shown()) ? newer(unknown.stream().filter(file -> file.isFor(row.authority) && file.isNewerThan(Age.of(item)))) : Sets.NewerImports.NONE, models);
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
                .forEach(name -> result.put(name, Overviews.row(name, List.of(), from, step, times).row()));
        var oldest = new HashMap<String, Age>();
        // Many imports overlap. Thus only the sets of one authority are in the memory.
        var newer = database.write(connection -> {
            var distances = distances(connection, archive, from, to, authority);
            var others = otherContents(connection, archive, from, to, authority).keySet();
            try (var statement = connection.prepareStatement("""
                    SELECT id, authority, lower(valid) AS first, upper(valid) AS last, status, created, made, completed, other_times, old_versions, is_uncertain FROM delivered_set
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
                            put(result, oldest, present, items, from, step, times);
                            items.clear();
                            present = name;
                        }
                        items.add(item(item(rows), distances.get(name), others));
                    }
                    put(result, oldest, present, items, from, step, times);
                }
            }
            return newer(connection, archive, oldest, authority, reading);
        });
        return new Sets.Overview(from, to, step.toSeconds(), times, List.copyOf(result.values()), newer);
    }

    // [impl->dsn~archive-newer-imports~1]
    /**
     * The imports that possibly have newer files for the period of an overview.
     *
     * @param oldest the age of the sets that apply in the period, for each authority with sets
     */
    private Sets.NewerImports newer(Connection connection, DeliveryArchive archive, Map<String, Age> oldest, String authority, Reading reading) throws SQLException {
        // Without a set in the period, only an import after the last one with sets can tell something new.
        var last = !oldest.isEmpty() ? null : Sql.query(connection, """
                SELECT r.ended FROM delivery_run r WHERE r.archive = ? AND r.status = 'COMPLETE' AND EXISTS (SELECT FROM delivery_run_set s WHERE s.run = r.id)
                ORDER BY r.started DESC, r.id DESC LIMIT 1""", row -> Sql.time(row, "ended"), archive.id()).stream().findFirst().orElse(Instant.EPOCH);
        var general = oldest.values().stream().reduce(Age::and).orElse(null);
        return newer(unknown(connection, archive, reading).stream().filter(file -> file.isFor(authority))
                .filter(file -> general == null ? !file.ended.isBefore(last) : file.isNewerThan(file.authority == null ? general : oldest.getOrDefault(file.authority, general))));
    }

    /** Only the authorities that the user can see have a row. */
    private static void put(Map<String, Sets.Row> result, Map<String, Age> oldest, String authority, List<Item> items, Instant from, Duration step, int times) {
        if (authority != null) {
            result.computeIfPresent(authority, (name, empty) -> {
                var row = Overviews.row(name, items, from, step, times);
                if (row.oldest() != null) {
                    oldest.put(name, row.oldest());
                }
                return row.row();
            });
        }
    }
}
