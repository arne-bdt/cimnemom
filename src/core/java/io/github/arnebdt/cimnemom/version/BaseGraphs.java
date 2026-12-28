package io.github.arnebdt.cimnemom.version;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;

/**
 * The base graphs in the memory of the process. Only graphs of the same series can share a base graph. The names of these graphs
 * are different only in the time at their end, for example the data of one authority and one profile. The datasets can be different.
 *
 * <p>A series can have more than one base graph. A sketch then shows the best one: it contains the smallest hash values of the
 * triples. Two graphs with many equal triples also have many equal values in their sketches. The register does not keep a graph
 * in memory.
 */
// [impl->dsn~similar-graphs~2]
final class BaseGraphs {

    static final int MIN_TRIPLES = 1_000;
    private static final int SKETCH_SIZE = 256;
    /** The estimate can be larger than the correct number. */
    private static final double TOLERANCE = 1.5;
    private static final Pattern TIME = Pattern.compile(":\\d{8}T\\d{6}(?:\\.\\d+)?Z$");

    private record Entry(WeakReference<GraphContent> graph, int size, int[] sketch) {
    }

    /** The lists never change. A change makes a new list. */
    private static final ConcurrentHashMap<String, List<Entry>> SERIES = new ConcurrentHashMap<>();

    private BaseGraphs() {
    }

    /** The name of a graph without the time at its end. */
    static String series(Node name) {
        return TIME.matcher(name.toString()).replaceFirst("");
    }

    /** Register a graph. Nobody can change it later. */
    static void add(String series, GraphContent graph) {
        if (graph.size() < MIN_TRIPLES) {
            return;
        }
        var entry = new Entry(new WeakReference<>(graph), graph.size(), sketch(graph.view().find()));
        SERIES.compute(series, (name, entries) -> {
            var next = new ArrayList<Entry>();
            if (entries != null) {
                entries.stream().filter(known -> !known.graph().refersTo(null)).forEach(next::add);
            }
            next.add(entry);
            return List.copyOf(next);
        });
    }

    static boolean contains(String series) {
        return SERIES.getOrDefault(series, List.of()).stream().anyMatch(entry -> !entry.graph().refersTo(null));
    }

    /** Forget the series without a graph in memory. */
    static void clean() {
        SERIES.keySet().forEach(series -> SERIES.computeIfPresent(series, (name, entries) ->
                entries.stream().allMatch(entry -> entry.graph().refersTo(null)) ? null : entries));
    }

    /**
     * Find the graph of the series with the smallest number of differences. The number is an estimate. If it is much too large for
     * each graph, the result is empty. This is usual for calculated values such as SV.
     */
    static Optional<GraphContent> find(String series, Set<Triple> content) {
        var entries = SERIES.getOrDefault(series, List.of());
        if (content.size() < MIN_TRIPLES || entries.isEmpty()) {
            return Optional.empty();
        }
        var sketch = sketch(content.iterator());
        GraphContent best = null;
        double smallest = Double.MAX_VALUE;
        for (var entry : entries) {
            var graph = entry.graph().get();
            double similarity = similarity(sketch, entry.sketch());
            double differences = (1 - similarity) / (1 + similarity) * ((double) content.size() + entry.size());
            if (graph != null && !graph.isMissing() && differences < smallest && !GraphContent.needsNewBase(graph, (int) (differences / TOLERANCE))) {
                smallest = differences;
                best = graph;
            }
        }
        return Optional.ofNullable(best);
    }

    /** Find a graph of the series with exactly these triples. */
    // [impl->dsn~created-graphs~1]
    static Optional<GraphContent> findEqual(String series, Set<Triple> content) {
        var entries = SERIES.getOrDefault(series, List.of()).stream().filter(entry -> entry.size() == content.size()).toList();
        if (entries.isEmpty()) {
            return Optional.empty();
        }
        var sketch = sketch(content.iterator());
        return entries.stream().filter(entry -> Arrays.equals(entry.sketch(), sketch)).map(entry -> entry.graph().get())
                .filter(graph -> graph != null && !graph.isMissing() && contains(graph, content)).findFirst();
    }

    /** The graph only saves memory. If the process cannot read it now, the search continues. */
    private static boolean contains(GraphContent graph, Set<Triple> triples) {
        try {
            var view = graph.view();
            return triples.stream().allMatch(view::contains);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** The smallest different hash values of the triples, from small to large. */
    private static int[] sketch(Iterator<Triple> triples) {
        var largestFirst = new PriorityQueue<Integer>(SKETCH_SIZE, (a, b) -> Integer.compare(b, a));
        triples.forEachRemaining(triple -> {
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
