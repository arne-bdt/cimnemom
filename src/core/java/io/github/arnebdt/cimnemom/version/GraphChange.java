package io.github.arnebdt.cimnemom.version;

import java.util.HashSet;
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

    /** Keep only the changes that have an effect on the graph. */
    public GraphChange effectiveOn(Graph graph) {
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
