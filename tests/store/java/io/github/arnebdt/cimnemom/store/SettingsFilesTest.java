package io.github.arnebdt.cimnemom.store;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** Starts the store in its own process, because the files of the administrator are in the folder of the process. */
// [utest->dsn~settings~2]
@Timeout(120)
class SettingsFilesTest {

    private static final String STARTED = "Started StoreApplication";

    @TempDir
    private Path directory;

    /** @return the log until the end of the start */
    private String start(Map<String, String> files, Map<String, String> variables) throws IOException, InterruptedException {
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
        var builder = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-Xmx200m", "@" + arguments, StoreApplication.class.getName(),
                "--server.port=0", "--store.database.url=memory:").directory(directory.toFile()).redirectErrorStream(true).redirectOutput(log.toFile());
        builder.environment().putAll(variables);
        var store = builder.start();
        try {
            while (store.isAlive() && !Files.readString(log).contains(STARTED)) {
                Thread.sleep(50);
            }
            return Files.readString(log);
        } finally {
            store.destroyForcibly().waitFor(20, TimeUnit.SECONDS);
        }
    }

    /** The names of an application are in each line of the log. Thus this setting shows which source has priority. */
    @Test
    void theFileOfAServiceHasPriorityOverTheCommonFile() throws Exception {
        assertThat(start(Map.of(), Map.of())).contains(STARTED).contains("[cimnemom-store]");
        var common = "spring.application.name=common\nlogging.level.root=debug\n";
        assertThat(start(Map.of("common.properties", common), Map.of())).contains(STARTED).contains("[common]").contains("DEBUG");
        var files = Map.of("common.properties", common, "store.properties", "spring.application.name=own\n");
        assertThat(start(files, Map.of())).contains(STARTED).contains("[own]").contains("DEBUG");
        assertThat(start(files, Map.of("SPRING_APPLICATION_NAME", "variable"))).contains(STARTED).contains("[variable]").contains("DEBUG");
    }
}
