package io.github.arnebdt.cimnemom.nmm.validation;

import io.github.arnebdt.cimnemom.data.Database;
import io.github.arnebdt.cimnemom.nmm.model.RuleSets.Trigger;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import tools.jackson.databind.json.JsonMapper;

/** The permanent list of all validations and their reports. Each report belongs to one commit. */
// [impl->dsn~validation-reports~1]
public interface ValidationLog {

    enum Status {
        QUEUED, RUNNING,
        /** There is no result with the severity of the rule set. */
        CONFORMS,
        /** There are results with this severity. */
        VIOLATIONS,
        /** One or more sets of shapes gave no report. */
        INCOMPLETE,
        FAILED,
        /** No set of shapes applies to the data. */
        NOTHING,
        /** A newer change replaced the data before the start. */
        REPLACED;

        public boolean isDone() {
            return this != QUEUED && this != RUNNING;
        }
    }

    /**
     * One set of shapes in a validation.
     *
     * @param graphs  the names of the graphs in the context with the data
     * @param missing necessary profiles whose data did not exist
     * @param results the number of results, or null if there is no report
     * @param message the reason if the set was not used or if it gave an error, or null
     */
    record Step(String shapes, List<String> profiles, List<String> graphs, List<String> missing, Integer results, String message, boolean isError) {
    }

    /**
     * One validation.
     *
     * @param data  the names of the stored graphs whose data the validation read
     * @param steps the sets of shapes, after the end of the validation
     */
    record Report(UUID id, UUID commit, String branch, String ruleSet, Trigger trigger, Status status, List<String> mas, Instant scenarioTime,
                  String author, Instant created, Instant finished, int violations, int warnings, int infos, String message,
                  List<String> data, List<Step> steps) {

        /** The report without the authorities and the scenario time. */
        public Report withoutScope(String message) {
            return new Report(id, commit, branch, ruleSet, trigger, status, List.of(), null, author, created, finished, violations, warnings, infos, message, data, steps);
        }

        public Report with(Status status, String message, Instant finished) {
            return new Report(id, commit, branch, ruleSet, trigger, status, mas, scenarioTime, author, created, finished, violations, warnings, infos, message, data, steps);
        }
    }

    /** Add a validation, or replace it. The results are N-Triples, compressed with gzip, or null. */
    void put(String dataset, Report report, byte[] results);

    Optional<Report> get(String dataset, UUID id);

    Optional<byte[]> results(String dataset, UUID id);

    /** The validations from new to old, for one commit or for all. */
    List<Report> list(String dataset, UUID commit, int limit);

    /** The validations that did not end, by the name of the dataset. */
    Map<String, List<Report>> open();

    void delete(String dataset);

    void delete(String dataset, Collection<UUID> commits);

    /** A list for tests. The data is lost at the end of the process. */
    final class Memory implements ValidationLog {

        private record Row(Report report, byte[] results) {
        }

        private final Map<String, Map<UUID, Row>> rows = new ConcurrentHashMap<>();

        private Map<UUID, Row> of(String dataset) {
            return rows.computeIfAbsent(dataset.toLowerCase(java.util.Locale.ROOT), name -> new ConcurrentHashMap<>());
        }

        @Override
        public void put(String dataset, Report report, byte[] results) {
            of(dataset).put(report.id(), new Row(report, results));
        }

        @Override
        public Optional<Report> get(String dataset, UUID id) {
            return Optional.ofNullable(of(dataset).get(id)).map(Row::report);
        }

        @Override
        public Optional<byte[]> results(String dataset, UUID id) {
            return Optional.ofNullable(of(dataset).get(id)).map(Row::results);
        }

        @Override
        public List<Report> list(String dataset, UUID commit, int limit) {
            return sorted(of(dataset).values().stream().map(Row::report)).filter(report -> commit == null || report.commit().equals(commit)).limit(limit).toList();
        }

        private static Stream<Report> sorted(Stream<Report> reports) {
            return reports.sorted((a, b) -> b.id().toString().compareTo(a.id().toString()));
        }

        @Override
        public Map<String, List<Report>> open() {
            return Map.of();
        }

        @Override
        public void delete(String dataset) {
            rows.remove(dataset.toLowerCase(java.util.Locale.ROOT));
        }

        @Override
        public void delete(String dataset, Collection<UUID> commits) {
            of(dataset).values().removeIf(row -> commits.contains(row.report().commit()));
        }
    }

    /** The list in PostgreSQL. The report is JSON, because no query reads its parts. */
    record Postgres(Database database) implements ValidationLog {

        private static final JsonMapper JSON = JsonMapper.shared();

        @Override
        public void put(String dataset, Report report, byte[] results) {
            database.write(connection -> {
                try (var statement = connection.prepareStatement("INSERT INTO validation (id, dataset, commit, done, report, results) VALUES (?, lower(?), ?, ?, ?, ?) "
                        + "ON CONFLICT (id) DO UPDATE SET done = excluded.done, report = excluded.report, results = excluded.results")) {
                    statement.setObject(1, report.id());
                    statement.setString(2, dataset);
                    statement.setObject(3, report.commit());
                    statement.setBoolean(4, report.status().isDone());
                    // PostgreSQL cannot store the character with the code 0.
                    statement.setString(5, JSON.writeValueAsString(report).replace("\\u0000", ""));
                    statement.setBytes(6, results);
                    return statement.executeUpdate();
                }
            });
        }

        @Override
        public Optional<Report> get(String dataset, UUID id) {
            return select("dataset = lower(?) AND id = ?", 1, dataset, id).stream().findFirst();
        }

        @Override
        public Optional<byte[]> results(String dataset, UUID id) {
            return database.read(connection -> {
                try (var statement = connection.prepareStatement("SELECT results FROM validation WHERE dataset = lower(?) AND id = ?")) {
                    statement.setString(1, dataset);
                    statement.setObject(2, id);
                    try (var rows = statement.executeQuery()) {
                        return rows.next() ? Optional.ofNullable(rows.getBytes(1)) : Optional.empty();
                    }
                }
            });
        }

        @Override
        public List<Report> list(String dataset, UUID commit, int limit) {
            return commit == null ? select("dataset = lower(?)", limit, dataset) : select("dataset = lower(?) AND commit = ?", limit, dataset, commit);
        }

        private List<Report> select(String condition, int limit, Object... values) {
            return database.read(connection -> {
                try (var statement = connection.prepareStatement("SELECT report FROM validation WHERE " + condition + " ORDER BY id DESC LIMIT " + limit)) {
                    for (int i = 0; i < values.length; i++) {
                        statement.setObject(i + 1, values[i]);
                    }
                    var found = new ArrayList<Report>();
                    try (var rows = statement.executeQuery()) {
                        while (rows.next()) {
                            found.add(JSON.readValue(rows.getString(1), Report.class));
                        }
                    }
                    return found;
                }
            });
        }

        @Override
        public Map<String, List<Report>> open() {
            return database.read(connection -> {
                try (var statement = connection.prepareStatement("SELECT dataset, report FROM validation WHERE NOT done ORDER BY id"); var rows = statement.executeQuery()) {
                    var found = new java.util.TreeMap<String, List<Report>>();
                    while (rows.next()) {
                        found.computeIfAbsent(rows.getString(1), name -> new ArrayList<>()).add(JSON.readValue(rows.getString(2), Report.class));
                    }
                    return found;
                }
            });
        }

        @Override
        public void delete(String dataset) {
            database.write(connection -> {
                try (var statement = connection.prepareStatement("DELETE FROM validation WHERE dataset = lower(?)")) {
                    statement.setString(1, dataset);
                    return statement.executeUpdate();
                }
            });
        }

        @Override
        public void delete(String dataset, Collection<UUID> commits) {
            database.write(connection -> {
                try (var statement = connection.prepareStatement("DELETE FROM validation WHERE dataset = lower(?) AND commit = ANY (?)")) {
                    statement.setString(1, dataset);
                    statement.setArray(2, connection.createArrayOf("uuid", commits.toArray()));
                    return statement.executeUpdate();
                }
            });
        }
    }
}
