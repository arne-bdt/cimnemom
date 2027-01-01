package io.github.arnebdt.cimnemom.core.store;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicInteger;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** An empty database. All tests of this process share one server, and each database is independent. */
record TestDatabase(String name) {

    /** The tests stop only the process of the store, and never the server of the database. Thus it does not need to wait for the disk. */
    static final PostgreSQLContainer SERVER = new PostgreSQLContainer("postgres:18-alpine").withCommand("postgres", "-c", "fsync=off", "-c", "max_connections=300");
    private static final AtomicInteger COUNT = new AtomicInteger();

    static synchronized TestDatabase create() {
        SERVER.start();
        var database = new TestDatabase("test" + COUNT.incrementAndGet());
        try (var connection = DriverManager.getConnection(SERVER.getJdbcUrl(), SERVER.getUsername(), SERVER.getPassword()); var statement = connection.createStatement()) {
            statement.execute("create database " + database.name());
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
        return database;
    }

    String url() {
        return url(SERVER.getHost(), SERVER.getMappedPort(5432));
    }

    String url(String host, int port) {
        return "jdbc:postgresql://" + host + ":" + port + "/" + name;
    }

    HikariDataSource connect() {
        return connect(url());
    }

    static HikariDataSource connect(String url) {
        var settings = new HikariConfig();
        settings.setJdbcUrl(url);
        settings.setUsername("test");
        settings.setPassword("test");
        settings.setMinimumIdle(1);
        settings.setMaximumPoolSize(20);
        return new HikariDataSource(settings);
    }
}
