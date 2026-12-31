package io.github.arnebdt.cimnemom.nmm.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.text.TextLimits;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** The comparison of graphs with blank nodes. */
// [utest->dsn~file-limits~2]
@Timeout(60)
public class GraphComparisonTest {

    private static final TextLimits NORMAL = TextLimits.current();

    @AfterEach
    void resetLimits() {
        TextLimits.configure(NORMAL);
    }

    /** The limits of a service with a different processor time */
    public static TextLimits withTime(TextLimits limits, Duration time) {
        return new TextLimits(limits.nameGrowth(), limits.smallText(), limits.warnings(), limits.valueSize(), limits.elementSize(), limits.xmlDepth(), limits.xmlNames(), time,
                limits.readSpeed());
    }

    private static Node name(String name) {
        return NodeFactory.createURI("urn:" + name);
    }

    private static Graph graph(List<Triple> triples) {
        var graph = GraphMemFactory.createDefaultGraphSameTerm();
        triples.forEach(graph::add);
        return graph;
    }

    /** A ring of blank nodes that also have a link to the node some steps later. All nodes have the same position. */
    private static Graph ring(int size, int step) {
        var nodes = nodes(size);
        var triples = new ArrayList<Triple>();
        for (int i = 0; i < size; i++) {
            triples.add(Triple.create(nodes.get(i), name("p"), nodes.get((i + 1) % size)));
            triples.add(Triple.create(nodes.get(i), name("p"), nodes.get((i + step) % size)));
        }
        return graph(triples);
    }

    private static List<Node> nodes(int size) {
        var nodes = new ArrayList<Node>();
        for (int i = 0; i < size; i++) {
            nodes.add(NodeFactory.createBlankNode());
        }
        return nodes;
    }

    private static List<Triple> random(Random random, List<Node> nodes, int statements) {
        var triples = new ArrayList<Triple>();
        for (int i = 0; i < statements; i++) {
            triples.add(Triple.create(nodes.get(random.nextInt(nodes.size())), name("p" + random.nextInt(2)), nodes.get(random.nextInt(nodes.size()))));
        }
        return triples;
    }

    private static Triple replace(Triple triple, List<Node> before, List<Node> after) {
        return Triple.create(after.get(before.indexOf(triple.getSubject())), triple.getPredicate(), after.get(before.indexOf(triple.getObject())));
    }

    @Test
    void theResultIsTheSameAsTheOneOfJena() {
        int equal = 0;
        for (int seed = 0; seed < 5000; seed++) {
            var random = new Random(seed);
            var blank = nodes(1 + random.nextInt(6));
            var one = new ArrayList<>(blank);
            one.addAll(List.of(name("a"), name("b")));
            var triples = random(random, one, 1 + random.nextInt(9));
            var others = nodes(blank.size());
            Collections.shuffle(others, random);
            others.addAll(List.of(name("a"), name("b")));
            var other = new ArrayList<>(triples.stream().map(triple -> replace(triple, one, others)).toList());
            // A small difference: usually the graphs have the same number of statements.
            if (random.nextBoolean()) {
                other.set(random.nextInt(other.size()), random(random, others, 1).getFirst());
            }
            var expected = graph(triples).isIsomorphicWith(graph(other));
            assertThat(CimXml.isEqual(graph(triples), graph(other))).as("seed %d", seed).isEqualTo(expected);
            equal += expected ? 1 : 0;
        }
        assertThat(equal).isBetween(1500, 4500);
    }

    /** Each node has the same statements, thus only an attempt with each pair finds the result. */
    @Test
    void theComparisonOfSimilarNodesHasAnEnd() {
        assertThat(CimXml.isEqual(ring(60, 7), ring(60, 7))).isTrue();
        assertThat(CimXml.isEqual(ring(60, 7), ring(60, 8))).isFalse();
        assertThat(CimXml.isEqual(ring(60, 7), ring(60, 11))).isFalse();
    }

    /** Equal groups of nodes do not multiply the time. */
    @Test
    void manyEqualGroupsAreQuick() {
        var one = GraphMemFactory.createDefaultGraphSameTerm();
        var other = GraphMemFactory.createDefaultGraphSameTerm();
        for (var graph : List.of(one, other)) {
            for (int i = 0; i < 10_000; i++) {
                var nodes = nodes(2);
                graph.add(Triple.create(nodes.get(0), name("p"), nodes.get(1)));
                graph.add(Triple.create(nodes.get(1), name("q"), NodeFactory.createLiteralString("same")));
            }
        }
        assertThat(CimXml.isEqual(one, other)).isTrue();
        for (int i = 0; i < 5; i++) {
            ring(30, 7).find().forEach(one::add);
            ring(30, 7).find().forEach(other::add);
        }
        assertThat(CimXml.isEqual(one, other)).isTrue();
        ring(30, 7).find().forEach(one::add);
        ring(30, 8).find().forEach(other::add);
        assertThat(CimXml.isEqual(one, other)).isFalse();
    }

    @Test
    void theComparisonHasALimitForItsTime() {
        TextLimits.configure(withTime(NORMAL, Duration.ofMillis(500)));
        assertThatThrownBy(() -> CimXml.isEqual(ring(4000, 7), ring(4000, 8))).isInstanceOfSatisfying(VersionException.class, e -> assertThat(e.code()).isEqualTo(Code.TOO_LARGE))
                .hasMessageContaining("access.max-read-time");
    }
}
