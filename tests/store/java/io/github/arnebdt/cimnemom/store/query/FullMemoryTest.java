package io.github.arnebdt.cimnemom.store.query;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** If the loaded data fills the memory, the end of a query that keeps nothing would not help. */
// [utest->dsn~query-memory~2]
class FullMemoryTest {

    @Test
    @Timeout(240)
    void endsOnlyTheQueriesThatKeepRows(@TempDir Path directory) throws Exception {
        var classes = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        var arguments = Files.writeString(directory.resolve("arguments"), "-cp \"" + classes.replace(File.separator, "/") + "\"");
        var command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-Xmx400m", "-XX:+UseG1GC", "-XX:+ExplicitGCInvokesConcurrent", "-XX:ActiveProcessorCount=2",
                "-XX:+ExitOnOutOfMemoryError"));
        // The program that measures the coverage of the tests must also see this process.
        ManagementFactory.getRuntimeMXBean().getInputArguments().stream().filter(argument -> argument.startsWith("-javaagent:") && argument.contains("jacoco")).forEach(command::add);
        command.addAll(List.of("@" + arguments, FullMemory.class.getName()));
        var log = directory.resolve("log");
        var process = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            assertThat(process.waitFor(200, TimeUnit.SECONDS)).isTrue();
        } finally {
            process.destroyForcibly().waitFor();
        }
        var text = Files.readString(log);
        assertThat(process.exitValue()).as(text).isZero();
        assertThat(text.lines().filter(line -> line.contains("during an import"))).as(text).contains("export during an import: complete", "path during an import: complete")
                .allMatch(line -> line.endsWith(": complete"));
        assertThat(text).contains("\nexport: complete", "\ncount: complete", "\ngroups: complete", "\npath: complete", "\ncount after the sorts: complete");
        assertThat(text.lines().filter(line -> line.startsWith("sort: "))).hasSize(3).containsOnly("sort: MemoryException");
        // A complete collection stops all requests. Thus the watch does not do it for each query.
        assertThat(text).contains("requested collections: 1\n");
    }
}
