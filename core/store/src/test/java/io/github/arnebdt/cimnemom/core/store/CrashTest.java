package io.github.arnebdt.cimnemom.core.store;

import static io.github.arnebdt.cimnemom.core.store.Graphs.graph;
import static io.github.arnebdt.cimnemom.core.store.Graphs.triples;
import static org.assertj.core.api.Assertions.assertThat;

import com.zaxxer.hikari.HikariDataSource;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.ProcessBuilder.Redirect;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Connection;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ForkJoinPool;
import java.util.stream.IntStream;
import javax.sql.DataSource;
import org.apache.jena.graph.Graph;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Scenario 5 for the store: an own process saves without a break, and the test stops it with "kill -9". */
class CrashTest {

    private static final UUID HISTORY = new UUID(5, 5);
    private static final int KILLS = 4;
    private static final int PARTS = 3;

    /** The content of a part after the change with this number. Some of the versions are large, and all are similar to others. */
    private static Graph content(int number, int part) {
        var text = new StringBuilder(":n :number " + number + " ; :part " + part + " .");
        for (int i = 0; i < (number % 5 == 0 ? 20_000 : 50); i++) {
            text.append(":o").append(i).append(" :v ").append(i % 100 == 0 ? number : 0).append(" .\n");
        }
        return graph(text.toString());
    }

    /** A repeated request has the same identifier. */
    private static UUID change(int number) {
        return new UUID(6, number);
    }

    /** One save with three parts. The entries contain the number of the change, thus the test knows the expected content. */
    private static void save(Store store, int number) throws OutdatedException {
        var before = store.newest(HISTORY);
        var entries = before.entries();
        for (int part = 0; part < PARTS; part++) {
            var id = UUID.randomUUID();
            var old = entries.of("p" + part);
            store.write(new NewVersion(id, "p" + part, content(number, part), Set.of(), old.isEmpty() ? null : old.getFirst().version()));
            entries = entries.with(new Entry("p" + part, Instant.MIN, Instant.MAX, id));
        }
        store.save(before, entries, change(number), "Ada", "Change " + number, Store.Addition.NONE);
    }

    /** The process that the test stops. */
    static final class Saver {

        private Saver() {
        }

        /** @param args the database, the folder, and "stop" if the process must stop between a commit and its answer */
        public static void main(String[] args) throws Exception {
            var source = TestDatabase.connect(args[0]);
            var store = new Store(args[2].equals("stop") ? stopsAfterACommit(source) : source, Path.of(args[1]), ForkJoinPool.commonPool());
            for (int number = store.newest(HISTORY).number() + 1; ; number++) {
                System.out.println("start " + number);
                save(store, number);
                System.out.println("saved " + number);
            }
        }

        /** After the commit of some changes, the process tells this and waits for its end. */
        private static DataSource stopsAfterACommit(HikariDataSource source) {
            return proxy(DataSource.class, source, (name, result) -> {
                if (!name.equals("getConnection")) {
                    return result;
                }
                var connection = (Connection) result;
                return proxy(Connection.class, connection, (method, answer) -> {
                    if (method.equals("commit") && count(connection) % 4 == 3) {
                        System.out.println("committed");
                        Thread.sleep(60_000);
                    }
                    return answer;
                });
            });
        }

        private static int count(Connection connection) throws Exception {
            try (var statement = connection.createStatement(); var rows = statement.executeQuery("select count(*) from store.change")) {
                rows.next();
                int count = rows.getInt(1);
                connection.commit();
                return count;
            }
        }

        private interface After {
            Object change(String method, Object result) throws Exception;
        }

        private static <T> T proxy(Class<T> type, T target, After after) {
            return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (proxy, method, parameters) -> {
                try {
                    return after.change(method.getName(), method.invoke(target, parameters));
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
            }));
        }
    }

    @Test
    void eachSaveIsCompleteOrAbsent(@TempDir Path folder) {
        // Each database has its own sequence of crashes, and the sequences operate at the same time.
        IntStream.range(0, 4).parallel().forEach(sequence -> {
            try {
                crash(TestDatabase.create(), folder.resolve("files" + sequence), new Random(sequence), sequence % 2 == 1);
            } catch (Exception e) {
                throw new IllegalStateException("Sequence " + sequence, e);
            }
        });
    }

    private static void crash(TestDatabase database, Path folder, Random random, boolean isAfterCommit) throws Exception {
        for (int kill = 0; kill < KILLS; kill++) {
            var lines = run(database, folder, isAfterCommit ? -1 : random.nextInt(1500));
            try (var source = database.connect(); var store = new Store(source, folder, ForkJoinPool.commonPool())) {
                int last = store.newest(HISTORY).number();
                int answered = lines.stream().filter(line -> line.startsWith("saved")).mapToInt(line -> Integer.parseInt(line.substring(6))).max().orElse(0);
                int started = lines.stream().filter(line -> line.startsWith("start")).mapToInt(line -> Integer.parseInt(line.substring(6))).max().orElse(last);
                assertThat(last).as("a save with an answer exists").isGreaterThanOrEqualTo(answered).isLessThanOrEqualTo(started);
                if (isAfterCommit) {
                    assertThat(lines).endsWith("committed");
                    assertThat(last).as("the answer got lost, but the save exists").isEqualTo(started);
                }
                store.delete(store.unnamed());
                assertComplete(store, last);
                if (started > 0) {
                    save(store, started);
                    assertThat(store.newest(HISTORY).number()).as("the repeated request saves only one time").isEqualTo(started);
                    store.delete(store.unnamed());
                }
                assertComplete(store, started);
            }
        }
    }

    private static void assertComplete(Store store, int last) {
        var changes = store.changes(HISTORY);
        assertThat(changes).hasSize(last);
        for (var change : changes) {
            assertThat(change.id()).isEqualTo(change(change.number()));
            assertThat(change.parts()).hasSize(PARTS);
            var entries = store.state(HISTORY, change.number()).entries();
            assertThat(entries.all()).hasSize(PARTS);
            for (int part = 0; part < PARTS; part++) {
                assertThat(triples(store.graph(entries.of("p" + part).getFirst().version()))).isEqualTo(triples(content(change.number(), part)));
            }
        }
    }

    /**
     * Start the process, and stop it after some milliseconds.
     *
     * @param time a negative number if the process tells when it must stop
     * @return what the process wrote
     */
    private static List<String> run(TestDatabase database, Path folder, int time) throws IOException, InterruptedException {
        var process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-Xmx500m", "-XX:+UseSerialGC", "-cp", System.getProperty("java.class.path"),
                Saver.class.getName(), database.url(), folder.toString(), time < 0 ? "stop" : "continue").redirectError(Redirect.DISCARD).start();
        var lines = new ArrayList<String>();
        try (var output = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            for (var line = output.readLine(); line != null; line = output.readLine()) {
                lines.add(line);
                if (line.equals("committed")) {
                    process.toHandle().destroyForcibly();
                } else if (lines.size() == 1 && time >= 0) {
                    Thread.ofVirtual().start(() -> {
                        try {
                            Thread.sleep(time);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                        process.toHandle().destroyForcibly();
                    });
                }
            }
        }
        assertThat(process.waitFor()).as("the test stopped the process").isEqualTo(137);
        return lines;
    }
}
