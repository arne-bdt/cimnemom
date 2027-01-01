package io.github.arnebdt.cimnemom.core.grid;

import io.github.arnebdt.cimnemom.core.api.Period;
import io.github.arnebdt.cimnemom.core.grid.Study.Applies;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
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
        execute(Tables.class, "/db/grid.sql");
    }

    /** Make the tables of a script if they do not exist. */
    void execute(Class<?> module, String file) {
        transaction(connection -> {
            try (var script = module.getResourceAsStream(file); var statement = connection.createStatement()) {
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

    /** The lock makes a second administrator wait. Readers do not wait. */
    void setProfiles(List<ProfileSetting> profiles) {
        transaction(connection -> {
            try (var statement = connection.prepareStatement("""
                    lock table grid.profile in exclusive mode;
                    delete from grid.profile;
                    insert into grid.profile (id, applies, position)
                    select id, applies, position from unnest(?::text[], ?::text[]) with ordinality as new (id, applies, position)""")) {
                statement.setArray(1, connection.createArrayOf("text", profiles.stream().map(ProfileSetting::profile).toArray()));
                statement.setArray(2, connection.createArrayOf("text", profiles.stream().map(setting -> setting.applies().name()).toArray()));
                return statement.execute();
            }
        });
    }

    List<String> requiredChecks() {
        return read("select name from grid.required_check order by name", row -> row.getString(1));
    }

    void setRequiredChecks(Collection<String> names) {
        transaction(connection -> {
            try (var statement = connection.prepareStatement("""
                    lock table grid.required_check in exclusive mode;
                    delete from grid.required_check;
                    insert into grid.required_check (name) select unnest(?::text[])""")) {
                statement.setArray(1, connection.createArrayOf("text", names.toArray()));
                return statement.execute();
            }
        });
    }
}
