package io.github.arnebdt.cimnemom.nmm.workflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.nmm.config.TestSettings;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The folder with the workflows for all datasets. */
// [utest->dsn~supplied-workflows~1]
class SuppliedWorkflowsTest {

    private static Map<String, ?> read(String folder) throws IOException {
        return new SuppliedWorkflows(TestSettings.with(Map.of("nmm.engine.supplied-workflows", folder))).texts();
    }

    @Test
    void theProgramContainsOneWorkflow() throws IOException {
        assertThat(new SuppliedWorkflows(TestSettings.with(Map.of())).texts()).containsOnlyKeys("basic-study");
        assertThat(read("")).isEmpty();
        assertThat(read(" ")).isEmpty();
    }

    @Test
    void anOperatorUsesAnOwnFolder(@TempDir Path folder) throws IOException {
        assertThat(read(folder.toUri().toString())).isEmpty();
        // An incorrect file does not stop the service. The list of the workflows shows its problem.
        Files.writeString(folder.resolve("b.json"), "{");
        Files.writeString(folder.resolve("a.json"), "{\"title\":\"Ä\"}");
        Files.writeString(folder.resolve("a.txt"), "x");
        var address = folder.toUri().toString();
        assertThat(read(address.substring(0, address.length() - 1))).containsOnlyKeys("a", "b");
        assertThatThrownBy(() -> read(address + "absent")).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("nmm.engine.supplied-workflows");
    }
}
