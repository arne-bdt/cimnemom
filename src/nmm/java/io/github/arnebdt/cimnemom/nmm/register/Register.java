package io.github.arnebdt.cimnemom.nmm.register;

import de.soptim.opencgmes.cimxml.graph.CimHeaderForm;
import io.github.arnebdt.cimnemom.data.Database;
import io.github.arnebdt.cimnemom.nmm.model.CimXml;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Predicate;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.riot.RDFWriter;

/** The list of all exchanged models. It connects each identifier with the working data and the commit. */
// [impl->dsn~model-register~4]
public interface Register {

    /**
     * One exchanged model.
     *
     * @param model    the identifier
     * @param graph    the name of the graph with the working data
     * @param revision the commit with the content
     * @param version  the version in the header, or null
     * @param time     the time of the import or export
     * @param header   the header, as N-Triples
     * @param hasUserTime true if a user gave the scenario time for this export. Such a header is not the usual one of its content.
     */
    record Entry(String model, String graph, UUID revision, String version, Instant time, ExchangeLog.Type type, String header, boolean hasUserTime) {

        public Entry(String model, String graph, UUID revision, String version, Instant time, ExchangeLog.Type type, String header) {
            this(model, graph, revision, version, time, type, header, false);
        }

        public static Entry of(Node model, Part part, UUID revision, Instant time, ExchangeLog.Type type, Graph header) {
            var out = new ByteArrayOutputStream();
            RDFWriter.source(header).lang(Lang.NTRIPLES).output(out);
            var form = CimHeaderForm.of(header, model).orElseThrow();
            return new Entry(model.getURI(), part.model().getURI(), revision, WorkingData.value(header, model, form.version()), time, type,
                    out.toString(StandardCharsets.UTF_8));
        }

        /** Tell if only the source of this study contains this version. Then the service knows the header, but not the content. */
        // [impl->dsn~study-known-versions~2]
        public boolean isOnlyInSource() {
            return type == ExchangeLog.Type.SOURCE;
        }

        /** The same entry for a different commit with the same content. */
        public Entry at(UUID commit, ExchangeLog.Type as) {
            return new Entry(model, graph, commit, version, time, as, header, hasUserTime);
        }

        // [impl->dsn~master-data-export~3]
        public Entry withUserTime() {
            return new Entry(model, graph, revision, version, time, type, header, true);
        }

        public Graph headerGraph() {
            var graph = GraphMemFactory.createDefaultGraphSameTerm();
            RDFParser.fromString(header, Lang.NTRIPLES).parse(graph);
            return graph;
        }

        /** The same entry for a client that must not see links to these models. */
        public Entry withoutLinks(Predicate<String> isHidden) {
            var graph = headerGraph();
            graph.find().filterKeep(t -> t.getObject().isURI() && isHidden.test(t.getObject().getURI())).toList().forEach(graph::delete);
            var out = new ByteArrayOutputStream();
            RDFWriter.source(graph).lang(Lang.NTRIPLES).output(out);
            return new Entry(model, this.graph, revision, version, time, type, out.toString(StandardCharsets.UTF_8), hasUserTime);
        }

        /** The scenario time or the start of the period in the header, or null. */
        public Instant scenarioTime() {
            var graph = headerGraph();
            return CimXml.time(graph, node(), CimHeaderForm.of(graph, node()).orElseThrow());
        }

        /** Tell if the model applies only after a time. Without a time in its header, it applies always. */
        public boolean isLater(Instant now) {
            var time = scenarioTime();
            return time != null && time.isAfter(now);
        }

        public Node node() {
            return NodeFactory.createURI(model);
        }

        /** The values of a property that all forms of a header have, for example the dependencies. */
        public List<String> values(java.util.function.Function<CimHeaderForm, Node> property) {
            var graph = headerGraph();
            return WorkingData.values(graph, node(), property.apply(CimHeaderForm.of(graph, node()).orElseThrow()));
        }
    }

    /**
     * Add entries. An identifier that is in the register does not change, unless only the source of the study contained the model.
     *
     * @throws Database.DatabaseException if a different server exported the same version of the same data
     */
    void add(String dataset, List<Entry> entries);

    /** Delete all entries of a dataset. */
    void delete(String dataset);

    /** Delete the entries whose content was in one of these commits. */
    void delete(String dataset, Collection<UUID> commits);

    /** Find exchanged models with their identifiers. */
    Map<String, Entry> models(String dataset, Collection<String> models);

    /** All exchanged models of some working data, from new to old. */
    List<Entry> graphs(String dataset, Collection<String> graphs);

    /** A register for tests. The data is lost at the end of the process. */
    final class Memory implements Register {

        private final Map<String, Map<String, Entry>> datasets = new LinkedHashMap<>();

        @Override
        public synchronized void delete(String dataset) {
            dataset(dataset).clear();
        }

        @Override
        public synchronized void delete(String dataset, Collection<UUID> commits) {
            dataset(dataset).values().removeIf(entry -> commits.contains(entry.revision()));
        }

        synchronized void removeModels(String dataset, Collection<String> models) {
            dataset(dataset).keySet().removeAll(models);
        }

        private Map<String, Entry> dataset(String name) {
            return datasets.computeIfAbsent(name.toLowerCase(Locale.ROOT), key -> new LinkedHashMap<>());
        }

        @Override
        public synchronized void add(String dataset, List<Entry> entries) {
            var models = dataset(dataset);
            for (var entry : entries) {
                // The same rule as in the database.
                if (entry.type() == ExchangeLog.Type.EXPORT && !models.containsKey(entry.model()) && models.values().stream().anyMatch(other ->
                        other.type() == entry.type() && other.graph().equals(entry.graph()) && Objects.equals(other.version(), entry.version()))) {
                    throw new Database.DatabaseException(new SQLException("The version exists: " + entry.version(), "23505"));
                }
            }
            entries.forEach(entry -> models.merge(entry.model(), entry, (old, other) -> old.isOnlyInSource() ? other : old));
        }

        @Override
        public synchronized Map<String, Entry> models(String dataset, Collection<String> models) {
            var found = new LinkedHashMap<>(dataset(dataset));
            found.keySet().retainAll(models);
            return found;
        }

        @Override
        public synchronized List<Entry> graphs(String dataset, Collection<String> graphs) {
            return new ArrayList<>(dataset(dataset).values().stream().filter(entry -> graphs.contains(entry.graph())).toList()).reversed();
        }
    }

    /** The register in PostgreSQL. */
    record Postgres(Database database) implements Register {

        @Override
        public void delete(String dataset) {
            database.write(connection -> {
                try (var statement = connection.prepareStatement("DELETE FROM model WHERE dataset = ?")) {
                    statement.setString(1, dataset.toLowerCase(Locale.ROOT));
                    return statement.executeUpdate();
                }
            });
        }

        @Override
        public void delete(String dataset, Collection<UUID> commits) {
            database.write(connection -> delete(connection, dataset, commits));
        }

        static int delete(Connection connection, String dataset, Collection<UUID> commits) throws SQLException {
            try (var statement = connection.prepareStatement("DELETE FROM model WHERE dataset = ? AND revision = ANY(?)")) {
                statement.setString(1, dataset.toLowerCase(Locale.ROOT));
                statement.setArray(2, connection.createArrayOf("uuid", commits.toArray()));
                return statement.executeUpdate();
            }
        }

        @Override
        public void add(String dataset, List<Entry> entries) {
            database.write(connection -> insert(connection, dataset, entries));
        }

        static int insert(Connection connection, String dataset, List<Entry> entries) throws SQLException {
            int count = 0;
            try (var statement = connection.prepareStatement("INSERT INTO model (dataset, model, graph, revision, version, time, type, header, has_user_time) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT (dataset, model) DO UPDATE SET graph = excluded.graph, revision = excluded.revision, "
                    + "version = excluded.version, time = excluded.time, type = excluded.type, header = excluded.header, has_user_time = excluded.has_user_time WHERE model.type = 'SOURCE'")) {
                for (var entry : entries) {
                    statement.setString(1, dataset.toLowerCase(Locale.ROOT));
                    statement.setString(2, entry.model());
                    statement.setString(3, entry.graph());
                    statement.setObject(4, entry.revision());
                    statement.setString(5, entry.version());
                    statement.setObject(6, entry.time().atOffset(ZoneOffset.UTC));
                    statement.setString(7, entry.type().name());
                    statement.setString(8, entry.header());
                    statement.setBoolean(9, entry.hasUserTime());
                    count += statement.executeUpdate();
                }
            }
            return count;
        }

        @Override
        public Map<String, Entry> models(String dataset, Collection<String> models) {
            var found = new LinkedHashMap<String, Entry>();
            select(dataset, "model", models).forEach(entry -> found.put(entry.model(), entry));
            return found;
        }

        @Override
        public List<Entry> graphs(String dataset, Collection<String> graphs) {
            return select(dataset, "graph", graphs);
        }

        private List<Entry> select(String dataset, String column, Collection<String> values) {
            if (values.isEmpty()) {
                return List.of();
            }
            return database.read(connection -> {
                try (var statement = connection.prepareStatement("SELECT model, graph, revision, version, time, type, header, has_user_time FROM model "
                        + "WHERE dataset = ? AND " + column + " = ANY(?) ORDER BY id DESC")) {
                    statement.setString(1, dataset.toLowerCase(Locale.ROOT));
                    statement.setArray(2, connection.createArrayOf("text", values.toArray()));
                    return entries(statement);
                }
            });
        }

        private static List<Entry> entries(PreparedStatement statement) throws SQLException {
            var entries = new ArrayList<Entry>();
            try (var rows = statement.executeQuery()) {
                while (rows.next()) {
                    entries.add(new Entry(rows.getString(1), rows.getString(2), rows.getObject(3, UUID.class), rows.getString(4),
                            rows.getObject(5, OffsetDateTime.class).toInstant(), ExchangeLog.Type.valueOf(rows.getString(6)), rows.getString(7), rows.getBoolean(8)));
                }
            }
            return entries;
        }
    }
}
