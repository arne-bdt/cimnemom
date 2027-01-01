package io.github.arnebdt.cimnemom.core.store;

import java.time.Instant;
import java.util.Set;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;

/**
 * Two changes of the same property with different values. The values are statements, together with the content of their blank nodes. A decision thus
 * applies only to exactly these values.
 *
 * @param predicate null if one side deleted the object and the other side changed it. The values are then the complete object
 * @param base      the value that both sides started from
 * @param now       the saved value
 * @param mine      the value that somebody wants to save
 */
public record Conflict(String part, Instant from, Instant until, Node subject, Node predicate, Set<Triple> base, Set<Triple> now, Set<Triple> mine) {

    public Conflict {
        base = Set.copyOf(base);
        now = Set.copyOf(now);
        mine = Set.copyOf(mine);
    }
}
