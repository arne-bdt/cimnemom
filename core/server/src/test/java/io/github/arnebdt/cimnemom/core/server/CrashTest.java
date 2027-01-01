package io.github.arnebdt.cimnemom.core.server;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Scenario 5: the test stops the complete program with "kill -9" during saves and imports. The same test for the store is there with more stops. */
class CrashTest {

    private static final int KILLS = 3;
    private static final String GENERATOR = "HAMMARVATTNET_G1";
    private static final String POWER = "RotatingMachine.p";

    private static final Pattern STARTED = Pattern.compile("Tomcat started on port (\\d+)");

    /** One running program. It selects its port itself, and the log contains it. */
    private record Running(Process process, int port, Path log) {

        static Running start(String database, Path folder) throws Exception {
            var log = Files.createTempFile(Files.createDirectories(folder), "log", ".txt");
            var command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-Xmx500m", "-XX:+UseSerialGC", "-XX:TieredStopAtLevel=1", "-cp",
                    System.getProperty("java.class.path"), Program.class.getName(), "--logging.level.org.springframework.boot.tomcat=info", "--logging.level." + Errors.class.getName() + "=debug"));
            command.addAll(List.of(TestServer.arguments(database, folder, folder)));
            var process = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile()).start();
            var started = STARTED.matcher("");
            while (!started.find()) {
                assertThat(process.isAlive()).as(() -> text(log)).isTrue();
                Thread.sleep(50);
                started = STARTED.matcher(text(log));
            }
            return new Running(process, Integer.parseInt(started.group(1)), log);
        }

        private static String text(Path log) {
            try {
                return Files.readString(log);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        private Person ada() {
            return new Person(port, "Ada");
        }

        private void kill() throws InterruptedException {
            process.destroyForcibly().waitFor();
        }
    }

    /** What Ada knows after the stop. */
    private static final class Saver {

        private final List<String> answered;
        private String draft;
        private String value;

        private Saver(List<String> answered) {
            this.answered = answered;
        }

        /** Save one value after the other until the program stops. */
        private void run(Person ada, String study) {
            try {
                while (true) {
                    draft = ada.draft(study);
                    value = "-" + (answered.size() + 1);
                    ada.set(study, draft, GENERATOR, POWER, value);
                    ada.get(draft + "/preview");
                    assertThat(ada.save(draft, 1, value).status()).isEqualTo(200);
                    answered.add(value);
                }
            } catch (UncheckedIOException e) {
                // The program stopped.
            }
        }
    }

    private static int changes(String database) {
        try (var connection = DriverManager.getConnection(database, "test", "test"); var statement = connection.createStatement();
                var rows = statement.executeQuery("select count(*) from store.change")) {
            rows.next();
            return rows.getInt(1);
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    private static List<String> history(Person ada, String study) {
        return ada.get("/api/grids/" + study + "/history").valueStream().map(change -> change.get("text").asString()).toList().reversed();
    }

    @Test
    void eachSaveIsCompleteOrAbsent(@TempDir Path folder) {
        IntStream.range(0, 2).parallel().forEach(sequence -> {
            try {
                crash(folder.resolve("server" + sequence), sequence == 1, new Random(sequence));
            } catch (Exception e) {
                throw new IllegalStateException("Sequence " + sequence, e);
            }
        });
    }

    private static void crash(Path folder, boolean isAfterCommit, Random random) throws Exception {
        var database = TestServer.newDatabase();
        var running = Running.start(database, folder);
        var study = running.ada().importSmallGrid();
        var answered = new ArrayList<String>();
        for (int kill = 0; kill < KILLS; kill++) {
            var title = "Import " + kill;
            var ada = running.ada();
            int before = changes(database);
            var saver = new Saver(answered);
            var thread = Thread.ofVirtual().start(() -> saver.run(ada, study));
            ada.startImport(title, title);
            if (isAfterCommit) {
                int number = before + 1 + random.nextInt(4);
                while (changes(database) < number) {
                    Thread.onSpinWait();
                }
            } else {
                Thread.sleep(random.nextInt(600));
            }
            running.kill();
            thread.join();
            running = Running.start(database, folder);
            try {
                assertComplete(running.ada(), study, saver);
                assertOneImport(running.ada(), title);
            } catch (AssertionError e) {
                throw new AssertionError("After kill " + kill + ", the program told: " + Running.text(running.log()), e);
            }
        }
        running.kill();
    }

    private static void assertComplete(Person ada, String study, Saver saver) {
        var texts = history(ada, study);
        var saved = texts.subList(1, texts.size());
        if (saver.draft != null && saved.size() > saver.answered.size()) {
            saver.answered.add(saver.value);
        }
        assertThat(saved).isEqualTo(saver.answered);
        assertThat(ada.values(study, GENERATOR, POWER)).containsExactly(saved.isEmpty() ? "-4.20678" : saved.getLast());
        if (saver.draft != null) {
            // Ada does not know if her last request succeeded, and sends it again. If it did not, her unsaved change is lost.
            boolean isSaved = saved.contains(saver.value);
            assertThat(ada.save(saver.draft, 1, saver.value).status()).isEqualTo(isSaved ? 200 : 404);
            assertThat(history(ada, study)).isEqualTo(texts);
        }
    }

    private static void assertOneImport(Person ada, String title) {
        assertThat(ada.finished(ada.startImport(title, title)).get("state").asString()).isEqualTo("done");
        var studies = ada.get("/api/grids").valueStream().toList();
        assertThat(studies.stream().filter(line -> line.get("title").asString().equals(title))).hasSize(1);
        for (var line : studies) {
            assertThat(ada.get("/api/grids/" + line.get("ref").asString()).get("entries")).as("no study is empty").hasSize(4);
        }
    }
}
