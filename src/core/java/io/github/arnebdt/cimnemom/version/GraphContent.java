package io.github.arnebdt.cimnemom.version;

import de.soptim.opencgmes.cimxml.graph.FastDeltaGraph;
import java.util.Collection;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;

/**
 * The triples of a graph: a complete graph, or the differences from a complete graph. It never changes after its construction, thus
 * many threads, versions and datasets can use it.
 */
// [impl->dsn~immutable-states~3]
public final class GraphContent {

    /** @param database the owner of the identifiers */
    private record Key(Object database, long id) {
    }

    private static final Graph NOTHING = newGraph();
    static final GraphContent EMPTY = new GraphContent(null, null, NOTHING, NOTHING, newGraph());

    /** The complete graph, or null if this content is complete. */
    private final GraphContent base;
    private final Graph additions;
    private final Graph deletions;
    /** The complete graph, or null if this content has a base. The process can move the triples to a file. */
    private volatile Graph view;
    /** The name without the time, or null if this content is not complete or if it is a part of a change. */
    private final String series;
    private volatile Key key;

    private GraphContent(String series, GraphContent base, Graph additions, Graph deletions, Graph view) {
        this.series = series;
        this.base = base;
        this.additions = additions;
        this.deletions = deletions;
        this.view = view;
    }

    /** Make an empty graph. Many threads can read it, but only if nobody changes it at the same time. */
    static Graph newGraph() {
        return GraphMemFactory.createDefaultGraphSameTerm();
    }

    static GraphContent relative(GraphContent base, Graph additions, Graph deletions) {
        return additions.isEmpty() && deletions.isEmpty() ? base
                : new GraphContent(null, base, additions, deletions, null);
    }

    /**
     * Make a content from its differences.
     *
     * @param base a complete content
     */
    // [impl->dsn~content-base~1]
    public static GraphContent relative(GraphContent base, Collection<Triple> additions, Collection<Triple> deletions) {
        if (!base.isComplete()) {
            throw new IllegalArgumentException("The base is not a complete graph.");
        }
        // Most changes replace a value. Thus the nodes of the new triples are in the base also.
        var pool = new NodePool();
        var deleted = newGraph();
        for (var triple : deletions) {
            base.view.find(triple.getSubject(), triple.getPredicate(), Node.ANY).forEachRemaining(pool::share);
            deleted.add(pool.share(triple));
        }
        var added = newGraph();
        additions.forEach(triple -> added.add(pool.share(triple)));
        return relative(base, added, deleted);
    }

    /** Make a complete content that can be the base of similar graphs. */
    public static GraphContent complete(Node name, Consumer<Consumer<Triple>> triples) {
        var graph = newGraph();
        triples.accept(graph::add);
        return complete(BaseGraphs.series(name), graph);
    }

    private static GraphContent complete(String series, Graph graph) {
        var content = new GraphContent(series, null, NOTHING, NOTHING, graph);
        BaseGraphs.add(series, content);
        return content;
    }

    /**
     * Make a complete content that opens its file only for a search.
     *
     * @param source opens the file
     */
    // [impl->dsn~graph-files~3]
    public static GraphContent inFile(Node name, int triples, Supplier<Graph> source) {
        return new GraphContent(BaseGraphs.series(name), null, NOTHING, NOTHING, new LazyGraph(triples, source));
    }

    /** A content whose triples come from other contents. It keeps no triples, and it is never the base of similar graphs. */
    // [impl->dsn~replaced-graphs~1]
    static GraphContent calculated(Graph triples) {
        return new GraphContent(null, null, NOTHING, NOTHING, triples);
    }

    /** Release the memory of a complete content. The next search opens the file. */
    // [impl->dsn~graph-files~3]
    public void moveToFile(Supplier<Graph> source) {
        view = new LazyGraph(view.size(), source);
    }

    /** Tell if the triples, or the triples of the base, are in a file. */
    public boolean usesFile() {
        return root().view instanceof LazyGraph;
    }

    /** Tell if the database did not contain the triples when a search needed them. */
    public boolean isMissing() {
        return root().view instanceof LazyGraph graph && graph.isMissing();
    }

    /** Open the files of graphs at the same time. Without this, the first search opens them one after the other. */
    public static void open(Collection<Graph> views) {
        LazyGraph.open(views);
    }

    /** Test if a graph in memory has a similar name. */
    public static boolean hasSimilar(Node name) {
        return BaseGraphs.contains(BaseGraphs.series(name));
    }

    /** Make a complete content for other graphs of a request. If an equal one is in memory, they use that one. */
    // [impl->dsn~created-graphs~1]
    static GraphContent base(Node name, Set<Triple> triples) {
        return BaseGraphs.findEqual(BaseGraphs.series(name), triples).orElseGet(() -> {
            var pool = new NodePool();
            return complete(name, target -> triples.forEach(triple -> target.accept(pool.share(triple))));
        });
    }

    /** Make a content. If there is a similar complete graph, the result contains only the differences. */
    public static GraphContent of(Node name, Set<Triple> triples) {
        return of(BaseGraphs.series(name), triples, new NodePool());
    }

    /** If there is a similar base graph, the method does not make a complete graph. This is much faster. */
    // [impl->dsn~similar-graphs~2]
    static GraphContent of(String series, Set<Triple> triples, NodePool pool) {
        var similar = BaseGraphs.find(series, triples).flatMap(base -> differencesIfPossible(base, triples));
        if (similar.isPresent() && !needsNewBase(similar.get().root(), similar.get().differences())) {
            return similar.get();
        }
        var graph = newGraph();
        triples.forEach(triple -> graph.add(pool.share(triple)));
        return complete(series, graph);
    }

    /** A base only saves memory. If the process cannot read it now, the graph becomes a complete content. */
    private static Optional<GraphContent> differencesIfPossible(GraphContent base, Set<Triple> triples) {
        try {
            return Optional.of(differences(base, triples));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    private static GraphContent differences(GraphContent base, Set<Triple> triples) {
        // The added triples use the nodes of the base graph if possible. Thus they need less memory.
        var pool = new NodePool();
        var deletions = newGraph();
        base.view.find().filterDrop(triples::contains).forEachRemaining(triple -> deletions.add(pool.share(triple)));
        var additions = newGraph();
        triples.stream().filter(triple -> !base.view.contains(triple)).forEach(triple -> additions.add(pool.share(triple)));
        return relative(base, additions, deletions);
    }

    static boolean needsNewBase(GraphContent base, int differences) {
        return needsNewBase(base.size(), differences);
    }

    /** Test if the differences from a complete graph are so large that the other graph must also be complete. */
    static boolean needsNewBase(int size, int differences) {
        return differences > Math.max(BaseGraphs.MIN_TRIPLES, size / GraphState.MAX_DIFFERENCES_PART_OF_BASE);
    }

    public boolean isComplete() {
        return base == null;
    }

    /** The complete content that this content uses. */
    public GraphContent root() {
        return base == null ? this : base;
    }

    /** The name of the graph without the time at its end, or null if this content is not complete or if it is a part of a change. */
    public String series() {
        return series;
    }

    /** The graph for searches. Do not keep it: the process can move the triples of the base to a file. */
    public Graph view() {
        return base == null ? view : new FastDeltaGraph(base.view, additions, deletions);
    }

    Graph additions() {
        return additions;
    }

    Graph deletions() {
        return deletions;
    }

    /** The triples that are not in the root. */
    public Set<Triple> added() {
        return new HashSet<>(additions.find().toList());
    }

    /** The triples of the root that are not in this content. */
    public Set<Triple> removed() {
        return new HashSet<>(deletions.find().toList());
    }

    public int size() {
        return base == null ? view.size() : base.view.size() + additions.size() - deletions.size();
    }

    int differences() {
        return additions.size() + deletions.size();
    }

    // The identifier in the database

    /** The identifier of this content in a database, or null if the database does not contain it. */
    public Long id(Object database) {
        var known = key;
        return known != null && known.database() == database ? known.id() : null;
    }

    /** @param id the identifier, or null if the database does not contain the content now */
    public void setId(Object database, Long id) {
        key = id == null ? null : new Key(database, id);
    }
}
