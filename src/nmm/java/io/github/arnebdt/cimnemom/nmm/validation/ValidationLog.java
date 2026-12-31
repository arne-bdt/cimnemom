package io.github.arnebdt.cimnemom.nmm.validation;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.arnebdt.cimnemom.data.Database;
import io.github.arnebdt.cimnemom.nmm.model.RuleSets.Level;
import io.github.arnebdt.cimnemom.nmm.model.RuleSets.RuleSet;
import io.github.arnebdt.cimnemom.nmm.model.RuleSets.Severity;
import io.github.arnebdt.cimnemom.nmm.model.RuleSets.Trigger;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import tools.jackson.databind.json.JsonMapper;

/** The permanent list of all validations and their reports. Each report belongs to one commit. */
// [impl->dsn~validation-reports~3]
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
    record Step(String shapes, List<String> profiles, List<String> graphs, List<String> missing, Integer results, String message, boolean isError,
                @JsonInclude(JsonInclude.Include.NON_NULL) Reason reason) {
    }

    /** The reason why a set of shapes did not operate. */
    enum Reason { NO_DATA, DATA_IS_SOLVED, DATA_IS_NOT_SOLVED }

    /**
     * One rule with results.
     *
     * @param shapes    the name of the set of shapes
     * @param shape     the IRI of the rule. It is null for all rules without an IRI together.
     * @param published the severity in the shapes
     * @param severity  the severity in the rule set
     */
    record Rule(String shapes, String shape, Severity published, Level severity, int results) {
    }

    /**
     * One validation.
     *
     * <p>The status and the numbers apply after the own severities. The stored results contain only the published severities.
     *
     * @param data        the names of the stored graphs whose data the validation read
     * @param steps       the sets of shapes, after the end of the validation
     * @param rulesCommit the commit with the rule set, or null in a report from an older version
     * @param changed     the number of results whose own severity is different from the published one
     * @param off         the number of rules in the used sets of shapes that were off. It is 0 in a report from an older version.
     * @param rules       the rules with results. It is null in a list and in a report from an older version.
     * @param needsValidation true if the results do not agree with the rule set of the request. Other answers do not contain it.
     */
    record Report(UUID id, UUID commit, String branch, String ruleSet, Trigger trigger, Status status, List<String> mas, Instant scenarioTime,
                  String author, Instant created, Instant finished, int violations, int warnings, int infos, String message,
                  List<String> data, List<Step> steps, UUID rulesCommit, Integer changed, Integer off, @JsonInclude(JsonInclude.Include.NON_NULL) List<Rule> rules,
                  @JsonInclude(JsonInclude.Include.NON_NULL) Boolean needsValidation) {

        public Report {
            changed = Objects.requireNonNullElse(changed, 0);
            off = Objects.requireNonNullElse(off, 0);
        }

        /** The report without the authorities and the scenario time. */
        public Report withoutScope(String message) {
            return new Report(id, commit, branch, ruleSet, trigger, status, List.of(), null, author, created, finished, violations, warnings, infos, message, data, steps, rulesCommit, changed, off, rules, needsValidation);
        }

        public Report with(Status status, String message, Instant finished) {
            return new Report(id, commit, branch, ruleSet, trigger, status, mas, scenarioTime, author, created, finished, violations, warnings, infos, message, data, steps, rulesCommit, changed, off, rules, needsValidation);
        }

        /** The report for a list. */
        public Report withoutRules() {
            return new Report(id, commit, branch, ruleSet, trigger, status, mas, scenarioTime, author, created, finished, violations, warnings, infos, message, data, steps,
                    rulesCommit, changed, off, null, needsValidation);
        }

        public Report withRules(List<Rule> rules) {
            return new Report(id, commit, branch, ruleSet, trigger, status, mas, scenarioTime, author, created, finished, violations, warnings, infos, message, data, steps,
                    rulesCommit, changed, off, rules, needsValidation);
        }

        Report with(UUID rulesCommit, Boolean needsValidation) {
            return new Report(id, commit, branch, ruleSet, trigger, status, mas, scenarioTime, author, created, finished, violations, warnings, infos, message, data, steps,
                    rulesCommit, changed, off, rules, needsValidation);
        }

        /** Test if a set of shapes gave an error. The other sets can have results all the same. */
        public boolean hasError() {
            return steps.stream().anyMatch(Step::isError);
        }

        /** Apply a rule set to the rules with results. The status and the numbers change, but not the stored results. */
        // [impl->dsn~own-severities~1]
        Report judge(RuleSet ruleSet) {
            var levels = ruleSet.levels();
            var judged = rules.stream().map(rule -> new Rule(rule.shapes(), rule.shape(), rule.published(),
                    rule.shape() == null ? Level.of(rule.published()) : levels.getOrDefault(rule.shape(), Level.of(rule.published())), rule.results())).toList();
            var next = !status.isDone() || status == Status.FAILED || status == Status.REPLACED ? status
                    : judged.stream().anyMatch(rule -> rule.severity().isAtLeast(ruleSet.severity())) ? Status.VIOLATIONS
                    : hasError() ? Status.INCOMPLETE : steps.stream().allMatch(step -> step.results() == null) ? Status.NOTHING : Status.CONFORMS;
            return new Report(id, commit, branch, this.ruleSet, trigger, next, mas, scenarioTime, author, created, finished, count(judged, Level.VIOLATION),
                    count(judged, Level.WARNING), count(judged, Level.INFO), message, data, steps, rulesCommit,
                    judged.stream().filter(rule -> rule.severity() != Level.of(rule.published())).mapToInt(Rule::results).sum(), off, judged, needsValidation);
        }

        private static int count(List<Rule> rules, Level level) {
            return rules.stream().filter(rule -> rule.severity() == level).mapToInt(Rule::results).sum();
        }
    }

    /** A validation that did not end, and the hash of its input. The hash is null until its start. */
    record Open(Report report, String input) {
    }

    /** The same rule set, branch, authorities and time have the same value. It is null without a branch, because no newer version then exists. */
    // [impl->dsn~quality-gates~3]
    static String scope(String ruleSet, String branch, List<String> mas, Instant time) {
        return branch == null ? null : ValidationInput.hash(Stream.concat(Stream.of(ruleSet, branch, String.valueOf(time)), mas.stream().sorted()).toList());
    }

    private static String scope(Report report) {
        // Such a validation tells nothing about the data.
        return report.status() == Status.REPLACED || report.status() == Status.FAILED ? null : scope(report.ruleSet(), report.branch(), report.mas(), report.scenarioTime());
    }

    /**
     * Add a validation, or replace it.
     *
     * @param input   the hash of the input, or null if the service does not know it
     * @param results N-Triples, compressed with gzip, or null
     */
    void put(String dataset, Report report, String input, byte[] results);

    /**
     * Replace a validation. If somebody deleted it, for example together with its commit, it does not come back.
     *
     * @return false if the list does not contain the validation
     */
    boolean update(String dataset, Report report, String input, byte[] results);

    Optional<Report> get(String dataset, UUID id);

    Optional<byte[]> results(String dataset, UUID id);

    /** The validations from new to old, for one commit or for all. */
    List<Report> list(String dataset, UUID commit, int limit);

    /** The validations that did not end, by the name of the dataset. */
    Map<String, List<Report>> open();

    /** The validations of a dataset that did not end. */
    List<Open> open(String dataset);

    /** For each input, the newest validation that ended. */
    Map<String, Report> newestByInput(String dataset, Collection<String> inputs);

    /** For each scope, the newest validation that ended. */
    Map<String, Report> newestByScope(String dataset, Collection<String> scopes);

    void delete(String dataset);

    void delete(String dataset, Collection<UUID> commits);

    /** A list for tests. The data is lost at the end of the process. */
    final class Memory implements ValidationLog {

        private record Row(Report report, String input, byte[] results) {
        }

        private final Map<String, Map<UUID, Row>> rows = new ConcurrentHashMap<>();

        private Map<UUID, Row> of(String dataset) {
            return rows.computeIfAbsent(dataset.toLowerCase(java.util.Locale.ROOT), name -> new ConcurrentHashMap<>());
        }

        @Override
        public void put(String dataset, Report report, String input, byte[] results) {
            of(dataset).put(report.id(), new Row(report, input, results));
        }

        @Override
        public boolean update(String dataset, Report report, String input, byte[] results) {
            return of(dataset).replace(report.id(), new Row(report, input, results)) != null;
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
            var found = new java.util.TreeMap<String, List<Report>>();
            rows.forEach((dataset, reports) -> {
                var open = sorted(reports.values().stream().map(Row::report).filter(report -> !report.status().isDone())).toList().reversed();
                if (!open.isEmpty()) {
                    found.put(dataset, open);
                }
            });
            return found;
        }

        @Override
        public List<Open> open(String dataset) {
            return of(dataset).values().stream().filter(row -> !row.report().status().isDone()).map(row -> new Open(row.report(), row.input())).toList();
        }

        @Override
        public Map<String, Report> newestByInput(String dataset, Collection<String> inputs) {
            return newest(dataset, inputs, Row::input);
        }

        @Override
        public Map<String, Report> newestByScope(String dataset, Collection<String> scopes) {
            return newest(dataset, scopes, row -> scope(row.report()));
        }

        private Map<String, Report> newest(String dataset, Collection<String> keys, Function<Row, String> key) {
            var found = new HashMap<String, Report>();
            of(dataset).values().stream().filter(row -> row.report().status().isDone() && key.apply(row) != null && keys.contains(key.apply(row)))
                    .forEach(row -> found.merge(key.apply(row), row.report(), (a, b) -> a.id().toString().compareTo(b.id().toString()) > 0 ? a : b));
            return found;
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
        /** PostgreSQL cannot store the character with the code 0. After an escaped backslash, the same text is not this character. */
        private static final Pattern ZERO = Pattern.compile("(?<!\\\\)((?:\\\\\\\\)*)\\\\u0000");

        @Override
        public void put(String dataset, Report report, String input, byte[] results) {
            database.write(connection -> {
                try (var statement = connection.prepareStatement("INSERT INTO validation (id, dataset, commit, done, report, results, input, scope) "
                        + "VALUES (?, lower(?), ?, ?, ?, ?, ?, ?) ON CONFLICT (id) DO UPDATE SET done = excluded.done, report = excluded.report, results = excluded.results, "
                        + "input = excluded.input, scope = excluded.scope")) {
                    statement.setObject(1, report.id());
                    statement.setString(2, dataset);
                    statement.setObject(3, report.commit());
                    statement.setBoolean(4, report.status().isDone());
                    statement.setString(5, text(report));
                    statement.setBytes(6, results);
                    statement.setString(7, input);
                    statement.setString(8, scope(report));
                    return statement.executeUpdate();
                }
            });
        }

        @Override
        public boolean update(String dataset, Report report, String input, byte[] results) {
            return database.write(connection -> {
                try (var statement = connection.prepareStatement("UPDATE validation SET done = ?, report = ?, results = ?, input = ?, scope = ? WHERE dataset = lower(?) AND id = ?")) {
                    statement.setBoolean(1, report.status().isDone());
                    statement.setString(2, text(report));
                    statement.setBytes(3, results);
                    statement.setString(4, input);
                    statement.setString(5, scope(report));
                    statement.setString(6, dataset);
                    statement.setObject(7, report.id());
                    return statement.executeUpdate();
                }
            }) > 0;
        }

        private static String text(Report report) {
            return ZERO.matcher(JSON.writeValueAsString(report)).replaceAll("$1");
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
        public List<Open> open(String dataset) {
            return database.read(connection -> {
                try (var statement = connection.prepareStatement("SELECT report, input FROM validation WHERE NOT done AND dataset = lower(?)")) {
                    statement.setString(1, dataset);
                    var found = new ArrayList<Open>();
                    try (var rows = statement.executeQuery()) {
                        while (rows.next()) {
                            found.add(new Open(JSON.readValue(rows.getString(1), Report.class), rows.getString(2)));
                        }
                    }
                    return found;
                }
            });
        }

        @Override
        public Map<String, Report> newestByInput(String dataset, Collection<String> inputs) {
            return newest(dataset, "input", inputs);
        }

        @Override
        public Map<String, Report> newestByScope(String dataset, Collection<String> scopes) {
            return newest(dataset, "scope", scopes);
        }

        private Map<String, Report> newest(String dataset, String column, Collection<String> keys) {
            if (keys.isEmpty()) {
                return Map.of();
            }
            return database.read(connection -> {
                try (var statement = connection.prepareStatement("SELECT DISTINCT ON (" + column + ") " + column + ", report FROM validation "
                        + "WHERE done AND dataset = lower(?) AND " + column + " = ANY (?) ORDER BY " + column + ", id DESC")) {
                    statement.setString(1, dataset);
                    statement.setArray(2, connection.createArrayOf("text", keys.toArray()));
                    var found = new HashMap<String, Report>();
                    try (var rows = statement.executeQuery()) {
                        while (rows.next()) {
                            found.put(rows.getString(1), JSON.readValue(rows.getString(2), Report.class));
                        }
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
