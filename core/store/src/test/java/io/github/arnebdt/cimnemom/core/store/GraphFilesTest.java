package io.github.arnebdt.cimnemom.core.store;

import static io.github.arnebdt.cimnemom.core.store.Graphs.graph;
import static io.github.arnebdt.cimnemom.core.store.Graphs.packed;
import static io.github.arnebdt.cimnemom.core.store.Graphs.triples;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.arnebdt.cimnemom.core.store.GraphFiles.Key;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.stream.Collectors;
import org.apache.jena.graph.Graph;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GraphFilesTest {

    private static final int SIZE = 20_000;

    private final Random random = new Random(1);

    /** Some graphs are larger than one file. */
    private PackedGraph next(int number) {
        int size = random.nextInt(20) == 0 ? 1000 : random.nextInt(60);
        var text = new StringBuilder(":n :number " + number + " .");
        for (int i = 0; i < size; i++) {
            text.append(":o").append(i).append(" :v ").append(random.nextInt(50)).append(" .\n");
        }
        return (PackedGraph) packed(graph(text.toString()));
    }

    /** The model is a map. The files are small, thus the folder frequently starts a new one and deletes old ones. */
    @Test
    void keepsAllGraphsAndFewFiles(@TempDir Path folder) throws IOException {
        var model = new HashMap<Key, Graph>();
        var readers = new ArrayList<List<Graph>>();
        for (int start = 0; start < 10; start++) {
            var files = new GraphFiles(folder, model.keySet().stream().map(Key::version).collect(Collectors.toSet()), SIZE);
            for (int i = 0; i < 300; i++) {
                if (random.nextInt(5) < 2) {
                    var key = new Key(new UUID(start, i), random.nextBoolean());
                    var graph = next(i);
                    assertThat(triples(files.add(key, graph.bytes()))).isEqualTo(triples(graph));
                    model.put(key, graph);
                } else {
                    var version = new UUID(random.nextInt(start + 1), random.nextInt(300));
                    var open = files.get(new Key(version, false));
                    if (open != null && readers.size() < 50) {
                        readers.add(List.of(open, model.get(new Key(version, false))));
                    }
                    files.delete(List.of(version));
                    model.keySet().removeIf(key -> key.version().equals(version));
                }
            }
            model.forEach((key, graph) -> assertThat(triples(files.get(key))).isEqualTo(triples(graph)));
            long necessary = model.values().stream().mapToLong(graph -> ((PackedGraph) graph).bytes().limit() + 40L).sum();
            try (var found = Files.newDirectoryStream(folder, "graphs-*")) {
                long used = 0;
                for (var file : found) {
                    used += Files.size(file);
                }
                assertThat(used).as("less than a half of each file is free").isLessThanOrEqualTo(2 * necessary + 2 * SIZE);
            }
            files.close();
        }
        for (var reader : readers) {
            assertThat(triples(reader.getFirst())).as("a reader of a deleted graph can continue").isEqualTo(triples(reader.getLast()));
        }
    }
}
