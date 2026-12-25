package io.github.arnebdt.cimnemom.version;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.data.Blobs;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

// [utest->dsn~graph-files~1]
class GraphFilesTest {

    private static final List<String> NAMES = List.of("urn:SV:");
    private static final long NO_LIMIT = 1L << 40;

    @TempDir
    private Path directory;
    private final AtomicInteger reads = new AtomicInteger();

    private static Set<Triple> triples(int number) {
        var name = NodeFactory.createURI("urn:p" + number);
        return new HashSet<>(IntStream.range(0, 2000).mapToObj(i -> Triple.create(NodeFactory.createURI("urn:s" + i), name, NodeFactory.createLiteralString("" + i))).toList());
    }

    private Graph open(GraphFiles files, int number) {
        return files.open("k" + number, () -> {
            reads.incrementAndGet();
            return Blobs.write(triples(number).stream());
        });
    }

    private static void assertContent(Graph graph, int number) {
        assertThat(graph).isInstanceOf(PackedGraph.class);
        assertThat(new HashSet<>(graph.find().toList())).isEqualTo(triples(number));
    }

    private long size() throws IOException {
        try (var files = Files.list(directory)) {
            return files.mapToLong(file -> file.toFile().length()).sum();
        }
    }

    @Test
    void usesAFileAgainAfterARestart() {
        try (var files = new GraphFiles(directory, NO_LIMIT, NAMES)) {
            assertContent(open(files, 1), 1);
            assertThat(open(files, 1)).isSameAs(open(files, 1));
            assertThat(files.accepts("urn:SV:20260101T000000Z", 1000)).isTrue();
            assertThat(files.accepts("urn:SV:20260101T000000Z", 999)).isFalse();
            assertThat(files.accepts("urn:EQ:20260101T000000Z", 1000)).isFalse();
            assertThatThrownBy(() -> new GraphFiles(directory, NO_LIMIT, NAMES)).isInstanceOf(IllegalStateException.class).hasMessageContaining("own directory");
        }
        try (var files = new GraphFiles(directory, NO_LIMIT, NAMES)) {
            assertContent(open(files, 1), 1);
        }
        assertThat(reads).hasValue(1);
    }

    @Test
    void makesADamagedFileAgain() throws IOException {
        try (var files = new GraphFiles(directory, NO_LIMIT, NAMES)) {
            open(files, 1);
            open(files, 2);
        }
        var bytes = Files.readAllBytes(directory.resolve("k1.graph"));
        bytes[bytes.length / 2]++;
        Files.write(directory.resolve("k1.graph"), bytes);
        Files.write(directory.resolve("k2.graph"), new byte[0]);
        Files.write(directory.resolve("k3.tmp"), new byte[9]);
        try (var files = new GraphFiles(directory, NO_LIMIT, NAMES)) {
            assertContent(open(files, 1), 1);
            assertContent(open(files, 2), 2);
            assertThat(reads).hasValue(4);
            assertThat(directory.resolve("k3.tmp")).doesNotExist();
            assertThat(files.sizes().values().stream().mapToLong(Long::longValue).sum()).isEqualTo(size());
        }
    }

    @Test
    void neverUsesMoreSpaceThanTheLimit() throws IOException {
        long one;
        try (var files = new GraphFiles(directory, NO_LIMIT, NAMES)) {
            open(files, 0);
            one = size();
        }
        long limit = 8 * one;
        try (var files = new GraphFiles(directory, limit, NAMES)) {
            var first = open(files, 0);
            for (int i = 1; i <= 5; i++) {
                open(files, i);
            }
            // The graph 0 is in use, thus it stays. The graph 1 is the least recently used one.
            assertThat(first.contains(Triple.ANY)).isTrue();
            open(files, 6);
            assertThat(files.sizes()).containsOnlyKeys("k0", "k2", "k3", "k4", "k5", "k6");
            for (int i = 7; i < 60; i++) {
                assertContent(open(files, i), i);
                assertThat(size()).isLessThanOrEqualTo(limit);
            }
            // A thread can read a graph after the server deleted its file.
            assertThat(directory.resolve("k0.graph")).doesNotExist();
            assertContent(first, 0);
        }
        try (var files = new GraphFiles(directory, 2 * one, NAMES)) {
            assertThat(size()).isLessThanOrEqualTo(2 * one);
            assertContent(open(files, 70), 70);
        }
        try (var files = new GraphFiles(directory, 0, NAMES)) {
            assertThat(size()).isZero();
            assertContent(open(files, 71), 71);
        }
    }

    @Test
    void keepsAGraphInMemoryIfTheDirectoryIsNotWritable() throws IOException {
        try (var files = new GraphFiles(directory, NO_LIMIT, NAMES)) {
            Files.createDirectory(directory.resolve("k1.tmp"));
            assertContent(open(files, 1), 1);
            assertThat(files.sizes()).isEmpty();
        }
    }

    @Test
    void deletesTheFilesOfDeletedData() {
        try (var files = new GraphFiles(directory, NO_LIMIT, NAMES)) {
            open(files, 1);
            open(files, 2);
            files.clean(keys -> Set.of("k2"));
            assertThat(files.sizes()).containsOnlyKeys("k2");
            assertThat(directory.resolve("k1.graph")).doesNotExist();
        }
    }

    @Test
    void opensAFileOnlyForASearch() {
        try (var files = new GraphFiles(directory, NO_LIMIT, NAMES)) {
            var name = NodeFactory.createURI("urn:SV:20260101T000000Z");
            var content = GraphContent.inFile(name, 2000, () -> open(files, 1));
            assertThat(content.size()).isEqualTo(2000);
            assertThat(content.view().size()).isEqualTo(2000);
            assertThat(content.view().isEmpty()).isFalse();
            assertThat(reads).hasValue(0);
            var added = Triple.create(name, name, name);
            var state = GraphState.of(content);
            var change = new GraphChange();
            change.add(added);
            change.delete(triples(1).iterator().next());
            var next = state.apply("urn:SV", change, new NodePool());
            var expected = triples(1);
            expected.removeAll(change.deletions());
            expected.add(added);
            assertThat(new HashSet<>(next.view().find().toList())).isEqualTo(expected);
            // The server deletes the file, and a later search makes it again.
            files.clean(keys -> Set.of());
            assertThat(new HashSet<>(next.view().find().toList())).isEqualTo(expected);
            assertThat(reads).hasValue(2);
            assertThat(state.changesTo(next).additions()).containsExactly(added);
        }
    }

    @Test
    void manyThreadsCanUseTheSameFiles() {
        long limit = 200_000;
        try (var files = new GraphFiles(directory, limit, NAMES)) {
            var graphs = IntStream.range(0, 12).mapToObj(i -> (Graph) new LazyGraph(2000, () -> open(files, i))).toList();
            IntStream.range(0, 400).parallel().forEach(i -> assertThat(new HashSet<>(graphs.get(i % 12).find().toList())).isEqualTo(triples(i % 12)));
        }
    }
}
