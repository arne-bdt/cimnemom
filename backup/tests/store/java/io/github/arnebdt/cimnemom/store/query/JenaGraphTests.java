package io.github.arnebdt.cimnemom.store.query;

import static org.junit.jupiter.api.Assumptions.abort;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

import io.github.arnebdt.cimnemom.version.GraphPacker;
import io.github.arnebdt.cimnemom.version.PackedGraph;
import java.lang.reflect.InvocationTargetException;
import java.util.Arrays;
import java.util.Comparator;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import org.apache.jena.graph.BaseTestGraph;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.TestGraphListener;
import org.apache.jena.graph.TestReifier;
import org.apache.jena.graph.Triple;
import org.apache.jena.graph.impl.GraphBase;
import org.apache.jena.mem.AbstractGraphMemTest;
import org.apache.jena.mem.GraphMem;
import org.apache.jena.mem.store.TripleStore;
import org.apache.jena.util.iterator.ExtendedIterator;
import org.apache.jena.util.iterator.WrappedIterator;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;

/**
 * Runs the tests that Apache Jena has for its own graphs. Jena supplies them in the library jena-core with the classifier "tests".
 *
 * <p>The tests change a graph, but most of our graphs are only for reading. {@link #changeable} thus makes our graph again after each change.
 *
 * <p>Two groups of tests cannot use our graphs. TestFindLiterals, TestGraphPlain and TestGraphUtil make their own graphs. The other
 * test classes examine parts that only the graphs of Jena have, for example the hash tables of GraphMem, or Delta, MultiUnion and InfGraph.
 */
public final class JenaGraphTests {

    private JenaGraphTests() {
    }

    /**
     * All tests for a graph that accepts changes. A test that never asks for the graph is shown as skipped.
     *
     * @param graphs makes an empty graph
     */
    public static Stream<DynamicTest> of(Supplier<? extends Graph> graphs) {
        return Stream.of(tests(graphs, General::new, BaseTestGraph.class), tests(graphs, Listener::new, TestGraphListener.class),
                tests(graphs, Reifier::new, TestReifier.class)).flatMap(tests -> tests);
    }

    /**
     * All tests for a graph that is only for reading.
     *
     * @param view makes our graph with the triples of the given graph
     */
    public static Stream<DynamicTest> ofReadOnly(UnaryOperator<Graph> view) {
        Supplier<GraphMem> graphs = () -> changeable(view);
        return Stream.concat(of(graphs), tests(graphs, Memory::new, AbstractGraphMemTest.class));
    }

    private static <G extends Graph> Stream<DynamicTest> tests(Supplier<G> graphs, Function<Supplier<G>, Object> maker, Class<?> source) {
        return Arrays.stream(source.getMethods()).filter(method -> method.isAnnotationPresent(Test.class)).sorted(Comparator.comparing(method -> method.getName()))
                .map(method -> dynamicTest(source.getSimpleName() + "." + method.getName(), () -> {
                    var used = new AtomicInteger();
                    var test = maker.apply(() -> {
                        used.incrementAndGet();
                        return graphs.get();
                    });
                    try {
                        if (test instanceof Memory memory) {
                            memory.setUp();
                        }
                        method.invoke(test);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                    if (used.get() == 0) {
                        abort("This test of Jena makes its own graphs.");
                    }
                }));
    }

    static PackedGraph pack(Graph graph) {
        var packer = new GraphPacker();
        graph.find().forEachRemaining(packer);
        return PackedGraph.of(packer.pack());
    }

    /** A graph with the same triples that reads them only from parallel streams. Thus the tests of Jena for searches also examine the streams. */
    public static Graph byStreams(Graph graph) {
        return new GraphBase() {
            @Override
            protected ExtendedIterator<Triple> graphBaseFind(Triple pattern) {
                return WrappedIterator.create(stream(pattern.getSubject(), pattern.getPredicate(), pattern.getObject()).toList().iterator());
            }

            @Override
            public Stream<Triple> stream(Node subject, Node predicate, Node object) {
                return graph.stream(subject, predicate, object).parallel();
            }

            @Override
            protected boolean graphBaseContains(Triple pattern) {
                return stream(pattern.getSubject(), pattern.getPredicate(), pattern.getObject()).findAny().isPresent();
            }

            @Override
            protected int graphBaseSize() {
                return (int) stream().count();
            }
        };
    }

    /** A graph with the same triples that gives an error for each search with an iterator. */
    public static Graph onlyStreams(Graph graph) {
        return new GraphBase() {
            @Override
            protected ExtendedIterator<Triple> graphBaseFind(Triple pattern) {
                throw new IllegalStateException("This search must use a stream.");
            }

            @Override
            public Stream<Triple> stream(Node subject, Node predicate, Node object) {
                return graph.stream(subject, predicate, object);
            }

            @Override
            protected boolean graphBaseContains(Triple pattern) {
                return graph.contains(pattern);
            }
        };
    }

    /** A graph that accepts changes, and reads only from the graph under test. */
    private static GraphMem changeable(UnaryOperator<Graph> view) {
        return new Changeable(new Content(GraphMemFactory.createDefaultGraphSameTerm(), view));
    }

    private static final class Changeable extends GraphMem {
        private final TripleStore content;

        private Changeable(TripleStore content) {
            super(content);
            this.content = content;
        }

        @Override
        public boolean isEmpty() {
            return content.isEmpty();
        }
    }

    private static final class Content implements TripleStore {
        private final Graph triples;
        private final UnaryOperator<Graph> maker;
        /** The graph under test, or null after a change. */
        private Graph view;

        private Content(Graph triples, UnaryOperator<Graph> maker) {
            this.triples = triples;
            this.maker = maker;
        }

        private Graph view() {
            if (view == null) {
                view = maker.apply(triples);
            }
            return view;
        }

        @Override
        public void add(Triple triple) {
            triples.add(triple);
            view = null;
        }

        @Override
        public void remove(Triple triple) {
            triples.delete(triple);
            view = null;
        }

        @Override
        public void clear() {
            triples.clear();
            view = null;
        }

        @Override
        public int countTriples() {
            return view().size();
        }

        @Override
        public boolean isEmpty() {
            return view().isEmpty();
        }

        @Override
        public boolean contains(Triple pattern) {
            return view().contains(pattern);
        }

        @Override
        public Stream<Triple> stream() {
            return view().stream();
        }

        @Override
        public Stream<Triple> stream(Triple pattern) {
            return view().stream(pattern.getSubject(), pattern.getPredicate(), pattern.getObject());
        }

        @Override
        public ExtendedIterator<Triple> find(Triple pattern) {
            return view().find(pattern);
        }

        @Override
        public TripleStore copy() {
            var copy = GraphMemFactory.createDefaultGraphSameTerm();
            triples.find().forEachRemaining(copy::add);
            return new Content(copy, maker);
        }
    }

    private static final class General extends BaseTestGraph {
        private final Supplier<? extends Graph> graphs;

        private General(Supplier<? extends Graph> graphs) {
            this.graphs = graphs;
        }

        @Override
        public Graph getNewGraph() {
            return graphs.get();
        }
    }

    /** The same tests with a listener. It compares the graph with its copy after each event. Both are graphs under test. */
    private static final class Listener extends TestGraphListener {
        private Listener(Supplier<? extends Graph> graphs) {
            graphMaker = graphs::get;
        }

        @Override
        public Graph getNewGraph() {
            var graph = graphMaker.get();
            graph.getEventManager().register(new CheckChanges("our graph", graph));
            return graph;
        }
    }

    private static final class Reifier extends TestReifier {
        private Reifier(Supplier<? extends Graph> graphs) {
            graphMaker = graphs::get;
        }
    }

    private static final class Memory extends AbstractGraphMemTest {
        private final Supplier<GraphMem> graphs;

        private Memory(Supplier<GraphMem> graphs) {
            this.graphs = graphs;
        }

        @Override
        protected GraphMem createGraph() {
            return graphs.get();
        }
    }
}
