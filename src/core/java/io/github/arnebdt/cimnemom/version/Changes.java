package io.github.arnebdt.cimnemom.version;

import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.BiFunction;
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
