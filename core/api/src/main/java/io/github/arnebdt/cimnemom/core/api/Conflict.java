package io.github.arnebdt.cimnemom.core.api;

import java.util.Set;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;

/**
 * Two changes of the same property with different values. The values are statements, because a value can be a blank node with its own content. An empty
 * set means that the value is absent. A decision applies only to exactly these values.
 *
 * @param property null if one side deleted the object and the other side changed it. The values are then the complete object
 * @param before   the value that both sides started from
 * @param saved    the value that a different person saved
 * @param mine     the value of the draft
 */
public record Conflict(Part part, Period period, Node object, Node property, Set<Triple> before, Set<Triple> saved, Set<Triple> mine) {

    public Conflict {
        before = Set.copyOf(before);
        saved = Set.copyOf(saved);
        mine = Set.copyOf(mine);
    }
}
