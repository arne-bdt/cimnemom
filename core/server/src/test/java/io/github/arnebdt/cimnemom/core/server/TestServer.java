package io.github.arnebdt.cimnemom.core.server;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.springframework.context.ConfigurableApplicationContext;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** The complete program with an empty database. All tests of a process share one database server. */
public final class TestServer implements AutoCloseable {

    /** No test stops the database server, thus it does not need to wait for the disk. */
    private static final PostgreSQLContainer DATABASES = new PostgreSQLContainer("postgres:18-alpine").withCommand("postgres", "-c", "fsync=off", "-c", "max_connections=300");
    private static final AtomicInteger COUNT = new AtomicInteger();

    private final ConfigurableApplicationContext program;

    private TestServer(ConfigurableApplicationContext program) {
        this.program = program;
    }

    /** @param folder the files of the server. A component is in the folder "components" of the repository */
    public static TestServer start(Path folder, Path components, String... settings) {
        return new TestServer(Program.start(Stream.concat(Stream.of(arguments(newDatabase(), folder, components)), Stream.of(settings)).toArray(String[]::new)));
    }

    static String newDatabase() {
        synchronized (DATABASES) {
            DATABASES.start();
        }
        var name = "test" + COUNT.incrementAndGet();
        try (var connection = DriverManager.getConnection(DATABASES.getJdbcUrl(), DATABASES.getUsername(), DATABASES.getPassword()); var statement = connection.createStatement()) {
            statement.execute("create database " + name);
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
        return "jdbc:postgresql://" + DATABASES.getHost() + ":" + DATABASES.getMappedPort(5432) + "/" + name;
    }

    /** The settings of the program in its command. */
    static String[] arguments(String database, Path folder, Path components) {
        return List.of("--server.port=0", "--database.url=" + database, "--database.user=test", "--database.password=test", "--folder=" + folder,
                "--components=" + components, "--threads=4", "--login.test=Ada,Ben,Ines", "--logging.level.root=warn").toArray(String[]::new);
    }

    public int port() {
        return Integer.parseInt(program.getEnvironment().getProperty("local.server.port"));
    }

    public Person person(String name) {
        return new Person(port(), name);
    }

    <T> T part(Class<T> type) {
        return program.getBean(type);
    }

    static byte[] resource(String name) {
        try (var in = TestServer.class.getResourceAsStream("/" + name)) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void close() {
        program.close();
    }
}
