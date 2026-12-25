package io.github.arnebdt.cimnemom.version;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.junit.jupiter.api.Test;

// [utest->dsn~packed-graphs~1]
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
        return PackedGraph.of(packer.pack());
    }

    private static Graph random(Random random, int triples, int subjects, int predicates) {
        var graph = GraphContent.newGraph();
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

    @Test
    void refusesTermsThatTheFormatDoesNotSupport() {
        var name = NodeFactory.createURI("urn:a");
        var packer = new GraphPacker();
        packer.accept(Triple.create(name, name, NodeFactory.createTripleTerm(name, name, name)));
        assertThat(packer.pack()).isNull();
        var half = NodeFactory.createLiteralString("\ud800");
        packer = new GraphPacker();
        packer.accept(Triple.create(name, name, half));
        assertThat(packer.pack()).isNull();
        packer = new GraphPacker();
        packer.accept(Triple.create(name, name, NodeFactory.createLiteralString("?")));
        assertThat(PackedGraph.of(packer.pack()).contains(null, null, half)).isFalse();
        var many = new GraphPacker();
        for (int i = 0; i <= 1 << 16; i++) {
            many.accept(Triple.create(name, NodeFactory.createURI("urn:p" + i), name));
        }
        assertThat(many.pack()).isNull();
    }

    @Test
    void recognizesDamagedBytes() {
        var packer = new GraphPacker();
        random(new Random(2), 100, 10, 3).find().forEachRemaining(packer);
        var bytes = packer.pack();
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
