package io.github.arnebdt.cimnemom.version;

import java.lang.ref.WeakReference;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.apache.jena.graph.Graph;

/**
 * Finds a graph in the memory of the process that contains almost the same triples. The graphs can be in different datasets.
 *
 * <p>Each graph has a sketch: the smallest hash values of its triples. Two graphs with many equal triples also have
 * many equal values in their sketches. The register does not keep a graph in memory.
 */
// [impl->dsn~similar-graphs~1]
final class SimilarGraphs {

    static final int MIN_TRIPLES = 1_000;
    private static final int SKETCH_SIZE = 256;
    /** The estimate can be larger than the correct number. */
    private static final double TOLERANCE = 1.5;

    private record Entry(WeakReference<Graph> graph, int size, int[] sketch) {
    }

    private static final ConcurrentLinkedQueue<Entry> ENTRIES = new ConcurrentLinkedQueue<>();

    private SimilarGraphs() {
    }

    /** Register a graph. Nobody can change it later. */
    static void add(Graph graph) {
        if (graph.size() >= MIN_TRIPLES) {
            ENTRIES.add(new Entry(new WeakReference<>(graph), graph.size(), sketch(graph)));
        }
    }

    /**
     * Find the graph with the smallest number of differences. The number is an estimate. If it is much too large for each graph,
     * the result is empty. This is usual for calculated values such as SV.
     */
    static Optional<Graph> find(Graph content) {
        if (content.size() < MIN_TRIPLES) {
            return Optional.empty();
        }
        var sketch = sketch(content);
        Graph best = null;
        double smallest = Double.MAX_VALUE;
        for (var entries = ENTRIES.iterator(); entries.hasNext(); ) {
            var entry = entries.next();
            var graph = entry.graph().get();
            if (graph == null) {
                entries.remove();
                continue;
            }
            double similarity = similarity(sketch, entry.sketch());
            double differences = (1 - similarity) / (1 + similarity) * ((double) content.size() + entry.size());
            if (differences < smallest && !GraphState.needsNewBase(graph, (int) (differences / TOLERANCE))) {
                smallest = differences;
                best = graph;
            }
        }
        return Optional.ofNullable(best);
    }

    /** The smallest different hash values of the triples, from small to large. */
    private static int[] sketch(Graph graph) {
        var largestFirst = new PriorityQueue<Integer>(SKETCH_SIZE, (a, b) -> Integer.compare(b, a));
        graph.find().forEachRemaining(triple -> {
            int hash = mix(triple.hashCode());
            if (largestFirst.size() < SKETCH_SIZE) {
                if (!largestFirst.contains(hash)) {
                    largestFirst.add(hash);
                }
            } else if (hash < largestFirst.peek() && !largestFirst.contains(hash)) {
                largestFirst.poll();
                largestFirst.add(hash);
            }
        });
        return largestFirst.stream().mapToInt(Integer::intValue).sorted().toArray();
    }

    /** Distribute the hash values equally. This is the last step of MurmurHash3. */
    private static int mix(int hash) {
        int h = (hash ^ (hash >>> 16)) * 0x85ebca6b;
        h = (h ^ (h >>> 13)) * 0xc2b2ae35;
        return h ^ (h >>> 16);
    }

    /** The part of the triples that is in both graphs, from 0 to 1. */
    private static double similarity(int[] one, int[] other) {
        int i = 0;
        int j = 0;
        int all = 0;
        int equal = 0;
        while (all < SKETCH_SIZE && i < one.length && j < other.length) {
            if (one[i] == other[j]) {
                equal++;
                i++;
                j++;
            } else if (one[i] < other[j]) {
                i++;
            } else {
                j++;
            }
            all++;
        }
        return all == 0 ? 0 : (double) equal / all;
    }
}
