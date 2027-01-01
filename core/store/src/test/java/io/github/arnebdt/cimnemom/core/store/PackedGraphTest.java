package io.github.arnebdt.cimnemom.core.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Random;
import java.util.Set;
import java.util.Spliterator;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.junit.jupiter.api.Test;

class PackedGraphTest {

    private static final List<Node> TERMS = List.of(
            NodeFactory.createURI("urn:uuid:00000000-0000-0000-0000-000000000000"),
            NodeFactory.createURI("urn:uuid:ffffffff-ffff-ffff-ffff-ffffffffffff"),
            NodeFactory.createURI("urn:uuid:0a1b2c3d-4e5f-6071-8293-a4b5c6d7e8f9"),
            // These names look similar, but they are different terms.
            NodeFactory.createURI("urn:uuid:0A1B2C3D-4E5F-6071-8293-A4B5C6D7E8F9"),
            NodeFactory.createURI("urn:uuid:0a1b2c3d-4e5f-6071-8293-a4b5c6d7e8f"),
            NodeFactory.createURI("urn:uuid:0a1b2c3d04e5f-6071-8293-a4b5c6d7e8f9"),
            NodeFactory.createURI("http://example.org/ä#x"), NodeFactory.createURI(""),
            NodeFactory.createLiteralString(""), NodeFactory.createLiteralString("1"), NodeFactory.createLiteralString("http://example.org/ä#x"),
            NodeFactory.createLiteralString("😀\n\0"), NodeFactory.createLiteralLang("1", "en"), NodeFactory.createLiteralLang("1", "de-AT"),
            NodeFactory.createLiteralDT("1", XSDDatatype.XSDinteger), NodeFactory.createLiteralDT("01", XSDDatatype.XSDinteger),
            NodeFactory.createLiteralDT("1", XSDDatatype.XSDfloat), NodeFactory.createLiteralDT("no number", XSDDatatype.XSDfloat),
            NodeFactory.createBlankNode("1"), NodeFactory.createBlankNode("b"));

    private static PackedGraph pack(Graph graph) {
        var packer = new GraphPacker();
        graph.find().forEachRemaining(packer);
        return (PackedGraph) packer.pack();
    }

    private static Graph random(Random random, int triples, int subjects, int predicates) {
        var graph = Difference.newGraph();
        for (int i = 0; i < triples; i++) {
            var subject = random.nextInt(4) == 0 ? resource(random) : NodeFactory.createURI("urn:uuid:" + new java.util.UUID(7, random.nextInt(subjects)));
            var object = random.nextInt(3) == 0 ? TERMS.get(random.nextInt(TERMS.size())) : NodeFactory.createLiteralDT("" + random.nextInt(50), XSDDatatype.XSDfloat);
            graph.add(Triple.create(subject, NodeFactory.createURI("urn:p" + random.nextInt(predicates)), object));
        }
        return graph;
    }

    private static Node resource(Random random) {
        while (true) {
            var term = TERMS.get(random.nextInt(TERMS.size()));
            if (!term.isLiteral()) {
                return term;
            }
        }
    }

    private static void assertSame(Graph packed, Graph expected, Triple pattern) {
        var found = packed.find(pattern).toList();
        assertThat(new HashSet<>(found)).as(pattern.toString()).hasSameSizeAs(found).isEqualTo(Set.copyOf(expected.find(pattern).toList()));
        assertThat(packed.contains(pattern)).isEqualTo(!found.isEmpty());
        assertThat(stream(packed, pattern).toList()).isEqualTo(found);
        assertThat(stream(packed, pattern).parallel().toList()).isEqualTo(found);
        assertThat(stream(packed, pattern).count()).isEqualTo(found.size());
        var collected = new ArrayList<Triple>();
        packed.find(pattern).forEachRemaining(collected::add);
        assertThat(collected).isEqualTo(found);
    }

    private static Stream<Triple> stream(Graph graph, Triple pattern) {
        return graph.stream(pattern.getSubject(), pattern.getPredicate(), pattern.getObject());
    }

    @Test
    void findsTheSameTriplesAsJena() {
        var random = new Random(1);
        for (int size : new int[] {0, 1, 2, 30, 3000}) {
            for (int predicates : new int[] {1, 5, 200}) {
                var graph = random(random, size, Math.max(1, size / 8), predicates);
                var packed = pack(graph);
                assertThat(packed.size()).isEqualTo(graph.size());
                assertSame(packed, graph, Triple.ANY);
                var nodes = new ArrayList<>(TERMS);
                graph.find().forEachRemaining(triple -> nodes.addAll(List.of(triple.getSubject(), triple.getPredicate(), triple.getObject())));
                nodes.add(NodeFactory.createURI("urn:unknown"));
                nodes.add(NodeFactory.createURI("urn:uuid:12345678-0000-0000-0000-000000000000"));
                nodes.add(NodeFactory.createLiteralDT("1", XSDDatatype.XSDduration));
                var triples = graph.find().toList();
                for (int i = 0; i < 2000; i++) {
                    var known = triples.isEmpty() || random.nextInt(4) == 0 ? null : triples.get(random.nextInt(triples.size()));
                    var subject = known != null ? known.getSubject() : nodes.get(random.nextInt(nodes.size()));
                    var predicate = known != null ? known.getPredicate() : nodes.get(random.nextInt(nodes.size()));
                    var object = known != null ? known.getObject() : nodes.get(random.nextInt(nodes.size()));
                    int form = random.nextInt(8);
                    assertSame(packed, graph, Triple.createMatch((form & 1) == 0 ? subject : null, (form & 2) == 0 ? predicate : null, (form & 4) == 0 ? object : null));
                }
            }
        }
    }

    /** All patterns that the triple matches: with and without its subject, predicate and object. */
    private static List<Triple> patterns(Triple triple) {
        return IntStream.range(0, 8).mapToObj(form -> Triple.createMatch((form & 1) == 0 ? triple.getSubject() : null,
                (form & 2) == 0 ? triple.getPredicate() : null, (form & 4) == 0 ? triple.getObject() : null)).toList();
    }

    /** Split the source as often as possible, and examine the sizes. */
    private static void split(Spliterator<Triple> source, List<Triple> found) {
        long size = source.estimateSize();
        boolean isExact = source.hasCharacteristics(Spliterator.SIZED);
        assertThat(source.hasCharacteristics(Spliterator.SUBSIZED)).isEqualTo(isExact);
        assertThat(source.getExactSizeIfKnown()).isEqualTo(isExact ? size : -1);
        var first = source.trySplit();
        if (first == null) {
            assertThat(size).isLessThanOrEqualTo(1);
            int before = found.size();
            source.forEachRemaining(found::add);
            assertThat(found.size() - before).isBetween(isExact ? (int) size : 0, (int) size);
            assertThat(source.tryAdvance(found::add)).isFalse();
            assertThat(source.trySplit()).isNull();
            assertThat(source.estimateSize()).isZero();
            return;
        }
        assertThat(first.characteristics()).isEqualTo(source.characteristics());
        assertThat(first.estimateSize() + source.estimateSize()).isEqualTo(size);
        assertThat(Math.abs(first.estimateSize() - source.estimateSize())).isLessThanOrEqualTo(1);
        split(first, found);
        split(source, found);
    }

    @Test
    void threadsCanShareAStream() {
        var graph = random(new Random(3), 5000, 40, 3);
        var packed = pack(graph);
        int notExact = 0;
        for (var triple : graph.find().toList().subList(0, 50)) {
            for (var pattern : patterns(triple)) {
                var expected = packed.find(pattern).toList();
                var found = new ArrayList<Triple>();
                split(stream(packed, pattern).spliterator(), found);
                assertThat(found).isEqualTo(expected);

                // A thread can read some results before it splits the source.
                var source = stream(packed, pattern).spliterator();
                found.clear();
                assertThat(source.tryAdvance(found::add)).isTrue();
                split(source, found);
                assertThat(found).isEqualTo(expected);

                assertThat(source.characteristics() & (Spliterator.ORDERED | Spliterator.DISTINCT | Spliterator.NONNULL | Spliterator.IMMUTABLE | Spliterator.CONCURRENT))
                        .isEqualTo(Spliterator.ORDERED | Spliterator.DISTINCT | Spliterator.NONNULL | Spliterator.IMMUTABLE);
                assertThatThrownBy(() -> source.tryAdvance(null)).isInstanceOf(NullPointerException.class);
                assertThatThrownBy(() -> source.forEachRemaining(null)).isInstanceOf(NullPointerException.class);
                notExact += source.hasCharacteristics(Spliterator.SIZED) ? 0 : 1;
            }
        }
        // Only a search for a subject and an object without a predicate must read the triples to count them.
        assertThat(notExact).isEqualTo(50);
        assertThat(packed.stream().peek(triple -> {
            throw new IllegalStateException();
        }).count()).isEqualTo(packed.size());
    }

    @Test
    void manyThreadsReadOneGraph() throws Exception {
        var graph = random(new Random(4), 100_000, 10_000, 30);
        var packed = pack(graph);
        var expected = Set.copyOf(graph.find().toList());
        assertThat(packed.stream().parallel().collect(Collectors.toSet())).isEqualTo(expected);
        assertThat(packed.stream().parallel().filter(expected::contains).count()).isEqualTo(graph.size());
        // The threads do not change the sequence.
        var sequence = packed.find().toList();
        assertThat(packed.stream().parallel().toList()).isEqualTo(sequence);
        for (int i = 0; i < 100; i++) {
            assertThat(packed.stream().parallel().findFirst()).contains(sequence.getFirst());
        }
        try (var threads = Executors.newFixedThreadPool(16)) {
            var results = new ArrayList<Future<Boolean>>();
            for (int i = 0; i < 64; i++) {
                var predicate = NodeFactory.createURI("urn:p" + i % 30);
                boolean isParallel = i % 2 == 0;
                results.add(threads.submit(() -> {
                    var stream = packed.stream(null, predicate, null);
                    return (isParallel ? stream.parallel() : stream).collect(Collectors.toSet()).equals(graph.find(null, predicate, null).toSet());
                }));
            }
            for (var result : results) {
                assertThat(result.get()).isTrue();
            }
        }
    }

    @Test
    void anIteratorEndsWithAnError() {
        var packed = pack(random(new Random(5), 3, 1, 1));
        var found = packed.find();
        found.toList();
        assertThatThrownBy(found::next).isInstanceOf(NoSuchElementException.class);
        assertThatThrownBy(found::remove).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> packed.find(null, NodeFactory.createURI("urn:unknown"), null).next()).isInstanceOf(NoSuchElementException.class);
    }

    @Test
    void refusesTermsThatTheFormatDoesNotSupport() {
        var name = NodeFactory.createURI("urn:a");
        var half = NodeFactory.createLiteralString("\ud800");
        for (var term : List.of(NodeFactory.createTripleTerm(name, name, name), half)) {
            assertThatThrownBy(() -> new GraphPacker().accept(Triple.create(name, name, term))).isInstanceOf(IllegalArgumentException.class);
        }
        var packer = new GraphPacker();
        packer.accept(Triple.create(name, name, NodeFactory.createLiteralString("?")));
        assertThat(packer.pack().contains(null, null, half)).isFalse();
        var many = new GraphPacker();
        assertThatThrownBy(() -> IntStream.rangeClosed(0, 1 << 16).forEach(i -> many.accept(Triple.create(name, NodeFactory.createURI("urn:p" + i), name))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aStatementOccursOnlyOneTime() {
        var graph = random(new Random(6), 500, 20, 4);
        var packer = new GraphPacker();
        for (int i = 0; i < 3; i++) {
            graph.find().forEachRemaining(packer);
        }
        var packed = packer.pack();
        assertThat(packed.size()).isEqualTo(graph.size());
        graph.find().toList().stream().flatMap(triple -> patterns(triple).stream()).forEach(pattern -> assertSame(packed, graph, pattern));
    }

    /** The data types and properties of the two graphs have a different sequence, thus also different numbers. */
    @Test
    void findsTheMissingTriplesOfADifferentGraph() {
        var random = new Random(8);
        for (int size : new int[] {0, 1, 30, 3000}) {
            for (int round = 0; round < 10; round++) {
                var one = random(random, size, Math.max(1, size / 20), 3);
                var other = random(random, size, Math.max(1, size / 20), 5);
                one.find().filterKeep(triple -> random.nextBoolean()).forEach(other::add);
                var packed = pack(one);
                var missing = packed.missingIn(pack(other)).stream().mapToObj(packed::triple).toList();
                assertThat(missing).containsExactlyInAnyOrderElementsOf(one.find().filterDrop(other::contains).toList());
                assertThat(packed.missingIn(pack(one)).isEmpty()).isTrue();
            }
        }
    }

    @Test
    void recognizesDamagedBytes() {
        var packer = new GraphPacker();
        random(new Random(2), 100, 10, 3).find().forEachRemaining(packer);
        var bytes = packer.bytes();
        assertThat(PackedGraph.of(bytes)).isNotNull();
        for (int i = 0; i < bytes.limit(); i++) {
            bytes.put(i, (byte) (bytes.get(i) ^ 4));
            assertThat(PackedGraph.of(bytes)).isNull();
            bytes.put(i, (byte) (bytes.get(i) ^ 4));
        }
        assertThat(PackedGraph.of(bytes.duplicate().limit(bytes.limit() - 1).slice())).isNull();
        assertThat(PackedGraph.of(ByteBuffer.allocate(0))).isNull();
    }
}
