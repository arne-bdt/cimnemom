package io.github.arnebdt.cimnemom.version;

import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.rdfpatch.RDFPatch;
import org.apache.jena.rdfpatch.RDFPatchOps;
import org.apache.jena.rdfpatch.changes.RDFChangesBase;
import org.apache.jena.sparql.core.Quad;
import org.apache.jena.sparql.util.NodeCmp;

/** The changes in all graphs of a dataset. The key of the default graph is {@link Quad#defaultGraphIRI}. */
public final class Changes {

    private final Map<Node, GraphChange> graphs = new TreeMap<>(NodeCmp::compareRDFTerms);

    /**
     * The same changes of one graph in the format of the database.
     *
     * @param additions the bytes, also if there are no additions
     */
    public record Blobs(byte[] additions, byte[] deletions) {
    }

    private record Known(GraphChange change, Blobs blobs) {
    }

    /** The bytes of changes that nobody can change. */
    private final Map<Node, Known> blobs = new HashMap<>();

    /**
     * A graph that the dataset does not contain before the commit.
     *
     * @param base the graph of the same changes that contains most of its triples, or null
     * @param step the change that makes the graph from its base. Without a base, it adds all triples.
     */
    // [impl->dsn~created-graphs~1]
    public record Created(Node base, GraphChange step) {
    }

    private record Prepared(GraphChange change, Created created, GraphContent content) {
    }

    /** More data about new graphs. The other changes contain all their triples also. Thus each test of the changes includes them. */
    private final Map<Node, Prepared> created = new HashMap<>();

    /**
     * Add a graph that the dataset does not contain now.
     *
     * @param content all its triples
     * @param created how to make the graph from a graph that these changes contain already
     */
    // [impl->dsn~created-graphs~1]
    public void create(Node name, Graph content, Created created) {
        var change = new GraphChange(new GraphStatements(() -> content), Set.of());
        graphs.put(key(name), change);
        this.created.put(key(name), new Prepared(change, created, null));
    }

    /** Tell how to make a new graph. The result is empty if a graph is not new, or if somebody changed it later. */
    public Optional<Created> created(Node graph) {
        return prepared(graph).filter(item -> item.content() == null).map(Prepared::created).filter(item -> item.base() == null || prepared(item.base()).isPresent());
    }

    private Optional<Prepared> prepared(Node graph) {
        var known = created.get(graph);
        return known != null && known.change() == graphs.get(graph) ? Optional.of(known) : Optional.empty();
    }

    /** The content of a new graph, if {@link #createAll} prepared it. */
    Optional<GraphContent> content(Node graph) {
        return prepared(graph).map(Prepared::content);
    }

    /** The graphs that must not exist before the commit. */
    public Set<Node> newGraphs() {
        return created.keySet().stream().filter(name -> prepared(name).isPresent()).collect(Collectors.toSet());
    }

    /**
     * Prepare the contents of new graphs from a client.
     *
     * @throws VersionException if a graph does not agree with its base
     */
    // [impl->dsn~created-graphs~1]
    public void createAll(Map<Node, Created> request) {
        var bases = new HashSet<Node>();
        request.forEach((name, item) -> {
            if (item.base() == null) {
                return;
            }
            var base = request.get(item.base());
            if (base == null || base.base() != null) {
                throw new VersionException(Code.INVALID, "The base of the new graph " + name + " must be a complete new graph of the same request: " + item.base());
            }
            bases.add(item.base());
        });
        var contents = new ConcurrentHashMap<Node, GraphContent>();
        // The other graphs need these. A search for similar graphs also finds them.
        GraphTasks.forEach(bases, name -> contents.put(name, GraphContent.base(name, request.get(name).step().additions())));
        GraphTasks.forEach(request.keySet().stream().filter(name -> !bases.contains(name) && request.get(name).base() != null).toList(),
                name -> contents.put(name, relative(name, contents.get(request.get(name).base()), request.get(name).step())));
        GraphTasks.forEachSeries(request.keySet().stream().filter(name -> !contents.containsKey(name)).toList(), 1,
                names -> contents.put(names.getFirst(), GraphContent.of(names.getFirst(), request.get(names.getFirst()).step().additions())));
        contents.forEach((name, content) -> {
            if (content.size() == 0) {
                throw new VersionException(Code.INVALID, "The new graph " + name + " has no statements.");
            }
            var change = new GraphChange(new GraphStatements(content::view), Set.of());
            graphs.put(name, change);
            created.put(name, new Prepared(change, null, content));
        });
    }

    private static GraphContent relative(Node name, GraphContent base, GraphChange step) {
        var view = base.view();
        if (!step.deletions().stream().allMatch(view::contains) || step.additions().stream().anyMatch(view::contains)) {
            throw new VersionException(Code.INVALID, "The differences of the new graph " + name + " do not agree with its base.");
        }
        return GraphContent.relative(base, step.additions(), step.deletions());
    }

    /** Add the changes of a graph that came from its bytes. */
    public void put(Node graph, GraphChange change, Blobs bytes) {
        graphs.put(key(graph), change);
        blobs.put(key(graph), new Known(change, bytes));
    }

    /** The bytes of a graph, if they are known and contain all its changes. */
    public Optional<Blobs> blobs(Node graph) {
        var known = blobs.get(graph);
        return known != null && known.change() == graphs.get(graph) ? Optional.of(known.blobs()) : Optional.empty();
    }

    /** Keep only the changes that have an effect. */
    Changes effective(BiFunction<Node, GraphChange, GraphChange> effect) {
        var result = new Changes();
        result.blobs.putAll(blobs);
        result.created.putAll(created);
        graphs.forEach((name, change) -> {
            var kept = effect.apply(name, change);
            if (!kept.isEmpty()) {
                result.graphs.put(name, kept);
            }
        });
        return result;
    }

    public Map<Node, GraphChange> graphs() {
        return graphs;
    }

    public GraphChange in(Node graph) {
        return graphs.computeIfAbsent(key(graph), name -> new GraphChange());
    }

    /** Test if it is useful to work on the graphs in many threads. */
    public boolean isLarge() {
        return graphs.values().stream().mapToLong(GraphChange::size).sum() > 10_000;
    }

    /** The number of statements that the changes keep in the memory. A new graph with a base needs only its differences. */
    // [impl->dsn~background-saving~2]
    public long statementsInMemory() {
        return graphs.entrySet().stream().mapToLong(entry -> content(entry.getKey()).map(content -> content.isComplete() ? content.size() : content.differences())
                .orElseGet(() -> entry.getValue().size())).sum();
    }

    /** The added statements of each graph. For a new graph with a base, these are only the ones that the base does not contain. */
    // [impl->dsn~background-saving~2]
    public List<Stream<Triple>> newStatements() {
        return graphs.entrySet().stream().map(entry -> content(entry.getKey()).map(content -> (content.isComplete() ? content.view() : content.additions()).stream())
                .orElseGet(() -> entry.getValue().additions().stream())).toList();
    }

    public boolean isEmpty() {
        return graphs.values().stream().allMatch(GraphChange::isEmpty);
    }

    public long additions() {
        return graphs.values().stream().mapToLong(change -> change.additions().size()).sum();
    }

    public long deletions() {
        return graphs.values().stream().mapToLong(change -> change.deletions().size()).sum();
    }

    public static Node key(Node graph) {
        return graph == null || Quad.isDefaultGraph(graph) ? Quad.defaultGraphIRI : graph;
    }

    /** Make the changes that replace the content of one graph. */
    public static Changes replace(State state, Node graph, Graph content) {
        var changes = new Changes();
        var change = changes.in(graph);
        var current = state.graph(graph);
        current.stream().filter(triple -> !content.contains(triple)).forEach(change::delete);
        content.stream().filter(triple -> !current.contains(triple)).forEach(change::add);
        return changes;
    }

    /** Read RDF Patch. Transactions in the patch have no effect: a commit is always complete. */
    public static Changes read(InputStream patch) {
        return of(RDFPatchOps.read(patch));
    }

    static Changes of(RDFPatch patch) {
        var changes = new Changes();
        patch.apply(new RDFChangesBase() {
            @Override
            public void add(Node g, Node s, Node p, Node o) {
                changes.in(g).add(triple(s, p, o));
            }

            @Override
            public void delete(Node g, Node s, Node p, Node o) {
                changes.in(g).delete(triple(s, p, o));
            }

            @Override
            public void txnAbort() {
                throw new VersionException(Code.INVALID, "The patch contains an aborted transaction (TA).");
            }
        });
        return changes;
    }

    private static Triple triple(Node s, Node p, Node o) {
        if (!(s.isURI() || s.isBlank()) || !p.isURI()) {
            throw new VersionException(Code.INVALID, "This is not an RDF statement: " + s + " " + p + " " + o);
        }
        return Triple.create(s, p, o);
    }

    /** Write RDF Patch. */
    public void write(OutputStream out) {
        RDFPatchOps.write(out, patch());
    }

    private RDFPatch patch() {
        return RDFPatchOps.build(collector -> {
            collector.txnBegin();
            graphs.forEach((name, change) -> {
                var graph = Quad.isDefaultGraph(name) ? null : name;
                change.deletions().forEach(t -> collector.delete(graph, t.getSubject(), t.getPredicate(), t.getObject()));
                change.additions().forEach(t -> collector.add(graph, t.getSubject(), t.getPredicate(), t.getObject()));
            });
            collector.txnCommit();
        });
    }
}
