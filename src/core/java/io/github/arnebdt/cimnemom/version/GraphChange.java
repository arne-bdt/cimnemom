package io.github.arnebdt.cimnemom.version;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Triple;

/** The triples that a change adds to a graph and deletes from it. */
public record GraphChange(Set<Triple> additions, Set<Triple> deletions) {

    public GraphChange() {
        this(new HashSet<>(), new HashSet<>());
    }

    public boolean isEmpty() {
        return additions.isEmpty() && deletions.isEmpty();
    }

    /** The two contents of this change, if it comes from them. */
    // [impl->dsn~replaced-graphs~1]
    public Optional<Replacement> replacement() {
        return additions instanceof GraphStatements statements && statements.replacement() != null && statements.replacement().change() == this
                ? Optional.of(statements.replacement()) : Optional.empty();
    }

    /** The content after this change, if it is known and if the change starts from this content. */
    // [impl->dsn~replaced-graphs~1]
    Optional<GraphContent> resultFrom(GraphContent content) {
        return replacement().filter(item -> item.before() == content).map(Replacement::after);
    }

    public int size() {
        return additions.size() + deletions.size();
    }

    /** Record an addition. An earlier deletion of the same triple has no effect after this. */
    public void add(Triple triple) {
        deletions.remove(triple);
        additions.add(triple);
    }

    /** Record a deletion. An earlier addition of the same triple has no effect after this. */
    public void delete(Triple triple) {
        additions.remove(triple);
        deletions.add(triple);
    }

    /** The change that cancels this one. */
    // [impl->dsn~import-differences~1]
    GraphChange opposite() {
        return new GraphChange(deletions, additions);
    }

    /**
     * Combine two steps into one. This needs no graph.
     *
     * @param next a step from the graph that this change makes. Each step can delete only existing triples and add only missing ones.
     */
    // [impl->dsn~import-differences~1]
    GraphChange then(GraphChange next) {
        var result = new GraphChange();
        // A triple that the two steps change in opposite directions is the same as before.
        addWithout(result.deletions, deletions, next.additions);
        addWithout(result.deletions, next.deletions, additions);
        addWithout(result.additions, additions, next.deletions);
        addWithout(result.additions, next.additions, deletions);
        return result;
    }

    private static void addWithout(Set<Triple> target, Set<Triple> triples, Set<Triple> without) {
        for (var triple : triples) {
            if (!without.contains(triple)) {
                target.add(triple);
            }
        }
    }

    /** Keep only the changes that have an effect on the graph. */
    public GraphChange effectiveOn(Graph graph) {
        if (deletions.isEmpty() && graph.isEmpty()) {
            return this;
        }
        // Usually, each change has an effect. Then no copy is necessary.
        if (additions.stream().noneMatch(graph::contains) && deletions.stream().allMatch(graph::contains)) {
            return this;
        }
        var effective = new GraphChange();
        additions.stream().filter(triple -> !graph.contains(triple)).forEach(effective.additions::add);
        deletions.stream().filter(graph::contains).forEach(effective.deletions::add);
        return effective;
    }
}
