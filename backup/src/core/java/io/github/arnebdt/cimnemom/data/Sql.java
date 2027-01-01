package io.github.arnebdt.cimnemom.data;

import io.github.arnebdt.cimnemom.data.Database.DatabaseException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Short forms for statements. */
public final class Sql {

    public interface Reader<T> {
        T read(ResultSet row) throws SQLException;
    }

    private Sql() {
    }

    public static <T> List<T> query(Connection connection, String sql, Reader<T> reader, Object... values) throws SQLException {
        try (var statement = connection.prepareStatement(sql)) {
            set(statement, values);
            try (var rows = statement.executeQuery()) {
                var result = new ArrayList<T>();
                while (rows.next()) {
                    result.add(reader.read(rows));
                }
                return result;
            }
        }
    }

    public static int update(Connection connection, String sql, Object... values) throws SQLException {
        try (var statement = connection.prepareStatement(sql)) {
            set(statement, values);
            return statement.executeUpdate();
        }
    }

    /** Execute one statement with many rows of values. The database gets all of them together. */
    public static void batch(Connection connection, String sql, List<Object[]> rows) throws SQLException {
        try (var statement = connection.prepareStatement(sql)) {
            for (var row : rows) {
                set(statement, row);
                statement.addBatch();
            }
            statement.executeBatch();
        }
    }

    private static void set(PreparedStatement statement, Object... values) throws SQLException {
        for (int i = 0; i < values.length; i++) {
            // The driver does not know this type.
            statement.setObject(i + 1, values[i] instanceof Instant time ? time.atOffset(ZoneOffset.UTC) : values[i]);
        }
    }

    /** The elements of a column with an array of texts. */
    public static List<String> texts(ResultSet row, String column) throws SQLException {
        return List.of((String[]) row.getArray(column).getArray());
    }

    public static JsonNode json(ResultSet row, String column) throws SQLException {
        var text = row.getString(column);
        return text == null ? null : JsonMapper.shared().readTree(text);
    }

    public static Instant time(ResultSet row, String column) throws SQLException {
        var time = row.getObject(column, OffsetDateTime.class);
        return time == null ? null : time.toInstant();
    }

    /** Test if a repetition of the same action can be successful. If not, the database operates, but it rejects this value. */
    public static boolean isTemporary(DatabaseException e) {
        var state = e.getCause() instanceof SQLException cause ? cause.getSQLState() : null;
        // 25: the database ended the transaction. 40: deadlock. 53, 57, 58: resources, stop and time limit. 55: lock.
        return state == null || List.of("08", "25", "40", "53", "55", "57", "58").contains(state.substring(0, 2));
    }
}
