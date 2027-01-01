package io.github.arnebdt.cimnemom.version;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.data.Blobs;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

// [utest->dsn~graph-files~3]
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

    /** The end of a query interrupts its thread, also while this thread opens a graph. The next query must find the file. */
    @Test
    void keepsTheFileAfterAnInterruption() throws IOException {
        var query = Thread.currentThread();
        try (var files = new GraphFiles(directory, NO_LIMIT, NAMES)) {
            assertContent(files.open("k1", () -> {
                query.interrupt();
                return Blobs.write(triples(1).stream());
            }), 1);
            assertThat(Thread.interrupted()).isTrue();
            assertThat(files.sizes()).containsOnlyKeys("k1");
            assertThatThrownBy(() -> files.open("k2", () -> {
                throw new MissingGraphException("The content is damaged.");
            })).isInstanceOf(MissingGraphException.class);
            assertThatThrownBy(() -> files.open("k2", () -> {
                throw new AssertionError("An error");
            })).isInstanceOf(AssertionError.class);
        }
        try (var files = new GraphFiles(directory, NO_LIMIT, NAMES)) {
            query.interrupt();
            var graph = open(files, 1);
            assertThat(Thread.interrupted()).isTrue();
            assertContent(graph, 1);
            assertThat(files.sizes()).containsOnlyKeys("k1");
        }
        assertThat(reads).hasValue(0);
    }

    @Test
    void neverUsesMoreSpaceThanTheLimit() throws IOException {
        long one;
        try (var files = new GraphFiles(directory, NO_LIMIT, NAMES)) {
            open(files, 0);
            one = size();
        }
        long limit = 8 * one;
        try (var files = new GraphFiles(directory, limit, NAMES, 1000, Duration.ZERO)) {
            var first = open(files, 0);
            var second = open(files, 1);
            for (int i = 2; i <= 5; i++) {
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
            assertThat(directory.resolve("k1.graph")).doesNotExist();
            assertContent(second, 1);
        }
        try (var files = new GraphFiles(directory, 2 * one, NAMES, 1000, Duration.ZERO)) {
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
            assertThat(directory.resolve("k1.tmp")).doesNotExist();
        }
    }

    @Test
    void parallelThreadsRespectTheLimit() {
        for (int round = 0; round < 10; round++) {
            long limit = 400_000;
            try (var files = new GraphFiles(directory.resolve("" + round), limit, NAMES, 1000, Duration.ZERO)) {
                var root = directory.resolve("" + round);
                IntStream.range(0, 60).parallel().forEach(i -> {
                    assertContent(open(files, i), i);
                    try (var found = Files.list(root)) {
                        assertThat(found.mapToLong(file -> file.toFile().length()).sum()).isLessThanOrEqualTo(limit);
                    } catch (IOException e) {
                        throw new java.io.UncheckedIOException(e);
                    }
                });
            }
        }
    }

    @Test
    void aQueryDoesNotMakeItsFilesAgain() {
        try (var files = new GraphFiles(directory, 400_000, NAMES)) {
            var graphs = IntStream.range(0, 20).mapToObj(i -> (Graph) new LazyGraph(2000, () -> open(files, i))).toList();
            for (int k = 0; k < 50; k++) {
                graphs.forEach(graph -> assertThat(graph.contains(Triple.ANY)).isTrue());
            }
            assertThat(reads).hasValueLessThan(40);
        }
    }

    @Test
    void aGraphThatIsTooLargeDoesNotDeleteOtherFiles() {
        try (var files = new GraphFiles(directory, 400_000, NAMES, 1000, Duration.ZERO)) {
            open(files, 1);
            open(files, 2);
            var large = files.open("large", () -> Blobs.write(IntStream.range(0, 9000)
                    .mapToObj(i -> Triple.create(NodeFactory.createURI("urn:s" + i), NodeFactory.createURI("urn:p"), NodeFactory.createLiteralString("" + i)))));
            assertThat(large.size()).isEqualTo(9000);
            assertThat(files.sizes()).containsOnlyKeys("k1", "k2");
        }
    }

    @Test
    void searchesDoNotDisturbTheSelectionOfOldFiles() throws Exception {
        try (var files = new GraphFiles(directory, 8_000_000, NAMES, 1000, Duration.ZERO)) {
            var graphs = IntStream.range(0, 60).mapToObj(i -> open(files, i)).toList();
            var stop = new java.util.concurrent.atomic.AtomicBoolean();
            var readers = IntStream.range(0, 3).mapToObj(t -> Thread.ofPlatform().start(() -> {
                for (int i = t; !stop.get(); i = (i + 7) % 60) {
                    graphs.get(i).contains(Triple.ANY);
                }
            })).toList();
            try {
                for (int i = 60; i < 300; i++) {
                    assertThat(open(files, i).size()).isEqualTo(2000);
                }
            } finally {
                stop.set(true);
                for (var reader : readers) {
                    reader.join();
                }
            }
        }
    }

    @Test
    void differencesUseTheFileOfTheirBase() {
        try (var files = new GraphFiles(directory, NO_LIMIT, NAMES)) {
            var name = NodeFactory.createURI("urn:SV:20260101T000000Z");
            var base = GraphContent.complete(name, target -> triples(1).forEach(target));
            var next = GraphContent.relative(base, List.of(Triple.create(name, name, name)), List.of());
            base.moveToFile(() -> open(files, 1));
            assertThat(((de.soptim.opencgmes.cimxml.graph.FastDeltaGraph) next.view()).getBase()).isInstanceOf(LazyGraph.class);
            assertThat(next.view().find().toList()).hasSize(2001);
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

    // [utest->dsn~graph-streams~1]
    @Test
    void aStreamOpensAFileAndContinuesAfterItsDeletion() {
        try (var files = new GraphFiles(directory, NO_LIMIT, NAMES)) {
            var graph = new LazyGraph(2000, () -> open(files, 1));
            assertThat(reads).hasValue(0);
            var stream = graph.stream();
            var name = NodeFactory.createURI("urn:s7");
            assertThat(graph.stream(name, null, null)).hasSize(1);
            assertThat(reads).hasValue(1);
            files.clean(keys -> Set.of());
            assertThat(directory.resolve("k1.graph")).doesNotExist();
            assertThat(stream.parallel().collect(Collectors.toSet())).isEqualTo(triples(1));
            // The next stream makes the file again.
            assertThat(graph.stream().count()).isEqualTo(2000);
            assertThat(reads).hasValue(2);
        }
        var missing = new LazyGraph(1, () -> {
            throw new MissingGraphException("test");
        });
        assertThatThrownBy(missing::stream).isInstanceOf(MissingGraphException.class);
        assertThat(missing.isMissing()).isTrue();
    }

    @Test
    void manyThreadsCanUseTheSameFiles() {
        long limit = 200_000;
        try (var files = new GraphFiles(directory, limit, NAMES)) {
            var graphs = IntStream.range(0, 12).mapToObj(i -> (Graph) new LazyGraph(2000, () -> open(files, i))).toList();
            IntStream.range(0, 400).parallel().forEach(i -> assertThat(new HashSet<>(graphs.get(i % 12).find().toList())).isEqualTo(triples(i % 12)));
            IntStream.range(0, 400).parallel().forEach(i -> assertThat(graphs.get(i % 12).stream().parallel().collect(Collectors.toSet())).isEqualTo(triples(i % 12)));
        }
    }

    @Test
    void aGraphThatTheFormatDoesNotSupportStaysInMemory() {
        try (var files = new GraphFiles(directory, NO_LIMIT, NAMES)) {
            var name = NodeFactory.createURI("urn:p");
            var triples = triples(1);
            triples.add(Triple.create(name, name, NodeFactory.createTripleTerm(name, name, name)));
            var graph = files.open("k1", () -> Blobs.write(triples.stream()));
            assertThat(new HashSet<>(graph.find().toList())).isEqualTo(triples);
            assertThat(files.sizes()).isEmpty();
        }
    }

    /** For example, Windows does not delete a file that a different process reads. */
    @Test
    void aFileThatTheServerCannotDeleteStaysInTheList() throws IOException {
        var blocked = Files.createDirectory(directory.resolve("k1.graph"));
        Files.write(blocked.resolve("content"), new byte[9]);
        try (var files = new GraphFiles(directory, 1_000_000, NAMES)) {
            // The server must count the size one time only. Otherwise, there is no space for other files.
            for (int i = 0; i < 50; i++) {
                assertContent(open(files, 1), 1);
            }
            assertThat(files.sizes()).containsOnlyKeys("k1");
            open(files, 2);
            assertThat(files.sizes()).containsOnlyKeys("k1", "k2");
            files.clean(keys -> Set.of());
            assertThat(files.sizes()).containsOnlyKeys("k1");
            // Later, the deletion is possible. Then the server uses a file again.
            Files.delete(blocked.resolve("content"));
            files.clean(keys -> Set.of());
            assertThat(files.sizes()).isEmpty();
            assertContent(open(files, 1), 1);
            assertThat(blocked).isRegularFile();
        }
    }
}
