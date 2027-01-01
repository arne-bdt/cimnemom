package io.github.arnebdt.cimnemom.core.grid;

import io.github.arnebdt.cimnemom.core.api.Period;
import io.github.arnebdt.cimnemom.core.grid.Study.Applies;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import javax.sql.DataSource;

/** The tables in grid.sql. They are small, and only the start and the administrator read them completely. */
final class Tables {

    private interface Work<T> {
        T run(Connection connection) throws SQLException;
    }

    private interface Row<T> {
        T read(ResultSet row) throws SQLException;
    }

    private final DataSource source;

    Tables(DataSource source) {
        this.source = source;
        execute(Tables.class.getResourceAsStream("/db/grid.sql"));
    }

    /** Make the tables of a script if they do not exist. */
    void execute(InputStream script) {
        transaction(connection -> {
            try (script; var statement = connection.createStatement()) {
                return statement.execute(new String(script.readAllBytes(), StandardCharsets.UTF_8));
            } catch (IOException e) {
                throw new IllegalStateException("The program is not complete.", e);
            }
        });
    }

    private <T> T transaction(Work<T> work) {
        try (var connection = source.getConnection()) {
            connection.setAutoCommit(false);
            try {
                var result = work.run(connection);
                connection.commit();
                return result;
            } catch (SQLException | RuntimeException | Error e) {
                connection.rollback();
                throw e;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("The database does not do its work: " + e.getMessage(), e);
        }
    }

    private <T> List<T> read(String query, Row<T> row) {
        return transaction(connection -> {
            try (var statement = connection.prepareStatement(query); var rows = statement.executeQuery()) {
                var result = new ArrayList<T>();
                while (rows.next()) {
                    result.add(row.read(rows));
                }
                return result;
            }
        });
    }

    List<Study> studies() {
        return read("select history, title, from_time, until_time, time_zone from grid.study", row -> new Study(row.getObject(1, UUID.class), row.getString(2),
                new Period(row.getObject(3, OffsetDateTime.class).toInstant(), row.getObject(4, OffsetDateTime.class).toInstant()), ZoneId.of(row.getString(5))));
    }

    /** A part of the transaction of its first change, so no study without a change can exist. */
    static void write(Connection connection, Study study) throws SQLException {
        try (var statement = connection.prepareStatement("insert into grid.study (history, title, from_time, until_time, time_zone) values (?, ?, ?, ?, ?)")) {
            statement.setObject(1, study.id());
            statement.setString(2, study.title());
            statement.setObject(3, study.period().from().atOffset(ZoneOffset.UTC));
            statement.setObject(4, study.period().until().atOffset(ZoneOffset.UTC));
            statement.setString(5, study.zone().getId());
            statement.executeUpdate();
        }
    }

    /** In the sequence of the administrator. */
    List<ProfileSetting> profiles() {
        return read("select id, applies from grid.profile order by position", row -> new ProfileSetting(row.getString(1), Applies.valueOf(row.getString(2))));
    }

    void setProfiles(List<ProfileSetting> profiles) {
        replace("grid.profile (position, id, applies)", IntStream.range(0, profiles.size())
                .<List<Object>>mapToObj(i -> List.of(i, profiles.get(i).profile(), profiles.get(i).applies().name())).toList());
    }

    List<String> requiredChecks() {
        return read("select name from grid.required_check order by name", row -> row.getString(1));
    }

    void setRequiredChecks(Collection<String> names) {
        replace("grid.required_check (name)", names.stream().<List<Object>>map(List::of).toList());
    }

    /** Write all rows of a table again. The lock makes a second administrator wait, and readers do not wait. */
    private void replace(String table, List<List<Object>> rows) {
        var name = table.substring(0, table.indexOf(' '));
        transaction(connection -> {
            try (var statement = connection.createStatement()) {
                statement.execute("lock table " + name + " in exclusive mode");
                statement.execute("delete from " + name);
            }
            for (var row : rows) {
                try (var insert = connection.prepareStatement("insert into " + table + " values (" + String.join(", ", Collections.nCopies(row.size(), "?")) + ")")) {
                    for (int i = 0; i < row.size(); i++) {
                        insert.setObject(i + 1, row.get(i));
                    }
                    insert.executeUpdate();
                }
            }
            return null;
        });
    }
}
