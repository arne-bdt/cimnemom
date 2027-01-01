package io.github.arnebdt.cimnemom.core.store;

import java.util.Set;
import java.util.UUID;
import org.apache.jena.graph.Graph;

/**
 * The content of a part, for {@link Store#write}.
 *
 * @param id      a new random identifier. Nobody can use it again for a different content, also not after the deletion of the version
 * @param graph   nobody changes it later. {@link GraphPacker} makes the smallest form
 * @param inputs  the versions that a calculation used, or an empty set
 * @param similar a written version that probably has almost the same statements, or null. It has an effect only on the size and the speed
 */
public record NewVersion(UUID id, String part, Graph graph, Set<UUID> inputs, UUID similar) {

    public NewVersion {
        inputs = Set.copyOf(inputs);
    }
}
