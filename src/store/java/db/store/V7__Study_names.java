package db.store;

import io.github.arnebdt.cimnemom.data.Blobs;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/**
 * A study had the name "scenario" before. This update changes the name of the graph with its origin in all commits, thus all other code knows
 * only the new name. The graph also names itself in its triples, and only a program can read them.
 */
// [impl->dsn~study-names~1]
public class V7__Study_names extends BaseJavaMigration {

    private static final String OLD = "cgmes:scenario";
    private static final String NEW = "cgmes:study";
    private static final Node OLD_NODE = NodeFactory.createURI(OLD);
    private static final Node NEW_NODE = NodeFactory.createURI(NEW);

    private static final String BOTH_NAMES = "SELECT string_agg(name, ', ' ORDER BY name) FROM dataset WHERE id IN (SELECT dataset FROM delta WHERE graph = ?) "
            + "AND id IN (SELECT dataset FROM delta WHERE graph = ?)";

    /** The contents of this graph, and the complete graphs that they are relative to. */
    private static final String CONTENTS = "WITH used AS (SELECT additions AS id FROM delta WHERE graph = ? UNION SELECT deletions FROM delta WHERE graph = ? "
            + "UNION SELECT content FROM snapshot WHERE graph = ?) "
            + "SELECT id FROM used WHERE id IS NOT NULL UNION SELECT base FROM content WHERE id IN (SELECT id FROM used) AND base IS NOT NULL";

    /** A commit lists its graphs, and the numbers of the objects for each graph. The sequence stays the same. */
    private static final String GRAPHS = "UPDATE event SET content = jsonb_set(content, '{commit,graphs}', (SELECT jsonb_agg(CASE WHEN name = to_jsonb(?::text) "
            + "THEN to_jsonb(?::text) ELSE name END ORDER BY number) FROM jsonb_array_elements(content #> '{commit,graphs}') WITH ORDINALITY AS list (name, number))) "
            + "WHERE content #> '{commit,graphs}' @> to_jsonb(?::text)";
    private static final String OBJECTS = "UPDATE event SET content = jsonb_set(content, '{commit,objects}', (SELECT jsonb_agg(CASE WHEN entry ->> 'graph' = ? "
            + "THEN jsonb_set(entry, '{graph}', to_jsonb(?::text)) ELSE entry END ORDER BY number) FROM jsonb_array_elements(content #> '{commit,objects}') WITH ORDINALITY AS list (entry, number))) "
            + "WHERE content #> '{commit,objects}' @> jsonb_build_array(jsonb_build_object('graph', ?::text))";

    @Override
    public void migrate(Context context) throws SQLException {
        var connection = context.getConnection();
        refuseBothNames(connection);
        var ids = new ArrayList<Long>();
        try (var statement = connection.prepareStatement(CONTENTS)) {
            for (int i = 1; i <= 3; i++) {
                statement.setString(i, OLD);
            }
            try (var rows = statement.executeQuery()) {
                while (rows.next()) {
                    ids.add(rows.getLong(1));
                }
            }
        }
        for (long id : ids) {
            rename(connection, id);
        }
        update(connection, "UPDATE delta SET graph = ? WHERE graph = ?", NEW, OLD);
        update(connection, "UPDATE snapshot SET graph = ? WHERE graph = ?", NEW, OLD);
        update(connection, GRAPHS, OLD, NEW, OLD);
        update(connection, OBJECTS, OLD, NEW, OLD);
    }

    /** A user can have a graph with the new name already. One graph must not get the contents of two, thus a person decides. */
    private static void refuseBothNames(Connection connection) throws SQLException {
        try (var statement = connection.prepareStatement(BOTH_NAMES)) {
            statement.setString(1, OLD);
            statement.setString(2, NEW);
            try (var rows = statement.executeQuery()) {
                rows.next();
                if (rows.getString(1) != null) {
                    throw new IllegalStateException("The update cannot change the graph " + OLD + " to " + NEW + ", because these datasets contain both graphs: " + rows.getString(1)
                            + ". The data did not change. Start the earlier version, copy the present data without the graph " + NEW + " into a new dataset, and delete the old one.");
                }
            }
        }
    }

    private static void rename(Connection connection, long id) throws SQLException {
        byte[] data;
        byte[] removed;
        try (var statement = connection.prepareStatement("SELECT data, removed FROM content WHERE id = ?")) {
            statement.setLong(1, id);
            try (var rows = statement.executeQuery()) {
                rows.next();
                data = rename(rows.getBytes(1));
                removed = rename(rows.getBytes(2));
            }
        }
        try (var statement = connection.prepareStatement("UPDATE content SET data = ?, removed = ?, hash = CASE WHEN hash IS NOT NULL THEN sha256(?) END WHERE id = ?")) {
            statement.setBytes(1, data);
            statement.setBytes(2, removed);
            statement.setBytes(3, data);
            statement.setLong(4, id);
            statement.executeUpdate();
        }
    }

    private static byte[] rename(byte[] blob) {
        return blob == null ? null : Blobs.write(Blobs.readTriples(blob).stream().map(t -> Triple.create(rename(t.getSubject()), rename(t.getPredicate()), rename(t.getObject()))));
    }

    private static Node rename(Node node) {
        return node.equals(OLD_NODE) ? NEW_NODE : node;
    }

    private static void update(Connection connection, String sql, String... parameters) throws SQLException {
        try (var statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < parameters.length; i++) {
                statement.setString(i + 1, parameters[i]);
            }
            statement.executeUpdate();
        }
    }
}
