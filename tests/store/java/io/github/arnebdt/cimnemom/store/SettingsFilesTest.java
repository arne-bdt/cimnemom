package io.github.arnebdt.cimnemom.store;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** Starts the store in its own process, because the files of the administrator are in the folder of the process. */
// [utest->dsn~settings~2]
@Timeout(120)
class SettingsFilesTest {

    private static final String STARTED = "The limits of this service: ";

    @TempDir
    private Path root;
    /** Most of the time of a start is work for one processor. Thus the tests make some starts at the same time. */
    private final ExecutorService threads = Executors.newFixedThreadPool(4);
    private int starts;

    @AfterEach
    void close() {
        threads.close();
    }

    /** Each start has a folder of its own. @return the log until the end of the start */
    private Future<String> start(Map<String, String> files, Map<String, String> variables) {
        var directory = root.resolve("" + starts++);
        return threads.submit(() -> start(directory, files, variables));
    }

    private static String start(Path directory, Map<String, String> files, Map<String, String> variables) throws IOException, InterruptedException {
        var config = Files.createDirectories(directory.resolve("config"));
        for (var file : files.entrySet()) {
            Files.writeString(config.resolve(file.getKey()), file.getValue());
        }
        var arguments = directory.resolve("arguments");
        var classes = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        // The tests have an own configuration for the log. The process must write the log of the product.
        Files.writeString(arguments, "-cp \"" + Stream.of(classes.split(File.pathSeparator)).filter(path -> !path.endsWith("test-classes")).map(path -> Path.of(path).toAbsolutePath().toString())
                .collect(Collectors.joining(File.pathSeparator)).replace(File.separator, "/") + "\"");
        var log = directory.resolve("store.log");
        var builder = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-Xmx200m", "-XX:TieredStopAtLevel=1", "@" + arguments, StoreApplication.class.getName(),
                "--server.port=0", "--store.database.url=memory:").directory(directory.toFile()).redirectErrorStream(true).redirectOutput(log.toFile());
        builder.environment().putAll(variables);
        var store = builder.start();
        try {
            while (store.isAlive() && !Files.readString(log).lines().anyMatch(line -> line.contains(STARTED) && line.endsWith("."))) {
                Thread.sleep(50);
            }
            // The warnings come after the line with the limits.
            Thread.sleep(200);
            return Files.readString(log);
        } finally {
            store.destroyForcibly().waitFor(20, TimeUnit.SECONDS);
        }
    }

    /** The log contains the effective values. Thus it also shows which source has priority. */
    @Test
    void theFileOfAServiceHasPriorityOverTheCommonFile() throws Exception {
        var common = "store.max-queries=33\naccess.max-body-size=2MB\n";
        var files = Map.of("common.properties", common, "store.properties", "store.max-queries=34\nstore.client-secret=unknown-to-all\n");
        var defaults = start(Map.of(), Map.of());
        var withCommon = start(Map.of("common.properties", common), Map.of());
        var withBoth = start(files, Map.of());
        var withVariable = start(files, Map.of("STORE_MAX_QUERIES", "35"));
        assertThat(defaults.get()).contains(STARTED).contains("store.max-queries=32,").contains("access.max-body-size=1MB,").contains("java-memory=").contains("work.threads=").contains("store.database.pool=").contains("store.database.pool-wait=30s,");
        assertThat(withCommon.get()).contains(STARTED).contains("store.max-queries=33,").contains("access.max-body-size=2MB,");
        assertThat(withBoth.get()).contains(STARTED).contains("store.max-queries=34,").contains("access.max-body-size=2MB,").doesNotContain("unknown-to-all");
        assertThat(withVariable.get()).contains(STARTED).contains("store.max-queries=35,").contains("access.max-body-size=2MB,");
    }

    // [utest->dsn~limit-settings~1]
    @Test
    void anIncorrectValueStopsTheStart() throws Exception {
        var logs = new LinkedHashMap<List<String>, Future<String>>();
        logs.put(List.of("The setting store.max-queries has the value 0. It must be from 1 to 10000."), start(Map.of("store.properties", "store.max-queries=0\n"), Map.of()));
        logs.put(List.of("The setting store.temporary-data.owner-timeout has the value 1s. It must be from 10s to 1d."),
                start(Map.of("store.properties", "store.temporary-data.owner-timeout=1s\n"), Map.of()));
        for (var name : List.of("store.query-memory", "store.max-text-size", "store.max-digits", "store.max-remembered-size", "access.max-name-growth", "access.max-warnings")) {
            logs.put(List.of("The setting " + name + " has the value 0", "It must be from 1"), start(Map.of("store.properties", name + "=0\n"), Map.of()));
        }
        logs.put(List.of("The setting store.memory-check-interval has the value 0s. It must be from 1ms to 1d."),
                start(Map.of("store.properties", "store.memory-check-interval=0s\n"), Map.of()));
        // Tomcat would read this as "no limit".
        logs.put(List.of("The setting server.tomcat.max-swallow-size has the value -1B. It must be from 1B to "), start(Map.of(), Map.of("SERVER_TOMCAT_MAX_SWALLOW_SIZE", "-1")));
        logs.put(List.of("The setting store.database.min-idle has the value 6. It must be from 0 to 5."),
                start(Map.of("store.properties", "store.database.pool=5\nstore.database.min-idle=6\n"), Map.of()));
        logs.put(List.of("The setting server.servlet.session.timeout has the value -1s. It must be from 1s to 365d."),
                start(Map.of("store.properties", "server.servlet.session.timeout=-1\n"), Map.of()));
        logs.put(List.of("The setting server.servlet.session.timeout has the value soon, which is not a time. It must be from 1s to 365d."),
                start(Map.of("store.properties", "server.servlet.session.timeout=soon\n"), Map.of()));
        for (var log : logs.entrySet()) {
            assertThat(log.getValue().get()).doesNotContain(STARTED).contains(log.getKey());
        }
    }

    /** Docker Compose supplies such a variable if the operator writes only its name into the file .env. */
    // [utest->dsn~limit-settings~1]
    @Test
    void aVariableWithoutAValueSelectsTheDefault() throws Exception {
        assertThat(start(Map.of(), Map.of("SERVER_SERVLET_SESSION_TIMEOUT", "", "STORE_STOP_TIMEOUT", "", "STORE_STOP_TIME", "", "WORK_THREADS", "")).get()).contains(STARTED)
                .contains("store.stop-timeout=2m,").contains("work.threads=");
    }

    // [utest->dsn~limit-settings~1]
    @Test
    void theLogTellsThatTwoSettingsDoNotAgree() throws Exception {
        var large = start(Map.of("common.properties", "access.max-update-size=200MB\n"), Map.of());
        var small = start(Map.of("store.properties", "store.unsaved-limit=180MB\nstore.stop-timeout=150s\nstore.temporary-data.limit=1GB\n"), Map.of("STORE_STOP_TIME", "150s"));
        assertThat(large.get()).contains(STARTED).contains("The setting server.tomcat.max-swallow-size is smaller than access.max-update-size.");
        assertThat(small.get()).contains(STARTED).contains("store.unsaved-limit permits 180MB").contains("store.stop-timeout is not shorter than store.stop-time")
                .contains("store.temporary-data.branch-limit is larger than store.temporary-data.limit");
    }
}
