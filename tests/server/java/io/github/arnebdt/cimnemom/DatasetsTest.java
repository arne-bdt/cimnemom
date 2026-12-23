package io.github.arnebdt.cimnemom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.util.unit.DataSize;

class DatasetsTest {

    // [utest->dsn~datasets~2]
    @Test
    void aDamagedDatasetDoesNotStopTheOthers(@TempDir Path directory) throws Exception {
        var settings = new ServerSettings(directory, null, Duration.ofSeconds(1), DataSize.ofMegabytes(1), List.of(), List.of());
        var datasets = new Datasets(settings);
        datasets.create("good");
        datasets.create("bad");
        datasets.close();
        Files.writeString(directory.resolve("bad/log.jsonl"), "damage\n");
        datasets = new Datasets(settings);
        assertThat(datasets.names()).containsExactly("good");
        var reopened = datasets;
        assertThatThrownBy(() -> reopened.get("bad")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> reopened.create("bad")).hasMessageContaining("exists");
        assertThat(Files.readString(directory.resolve("bad/log.jsonl"))).isEqualTo("damage\n");
        datasets.close();
    }
}
