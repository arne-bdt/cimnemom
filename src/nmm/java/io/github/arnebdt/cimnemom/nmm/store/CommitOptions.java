package io.github.arnebdt.cimnemom.nmm.store;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.apache.jena.graph.Node;

/**
 * What a commit needs in addition to its changes.
 *
 * @param id       the identifier of the new commit, or null if the store selects it
 * @param merged   the commit that the new commit merges, or null
 * @param isBeside if true, the branch does not move to the new commit
 * @param shapes   the graph with the shapes that the new data must not violate, or null for no validation
 * @param graphs   the graphs that these shapes apply to
 * @param disabled the IRIs of the shapes that the store must ignore
 * @param reverts  the commit whose changes the new commit cancels, or null
 */
public record CommitOptions(UUID id, String merged, boolean isBeside, String shapes, List<Node> graphs, List<String> disabled, UUID reverts) {

    public static final CommitOptions NONE = new CommitOptions(null, null, false, null, List.of(), List.of(), null);

    public CommitOptions withId(UUID id) {
        return new CommitOptions(id, merged, isBeside, shapes, graphs, disabled, reverts);
    }

    public CommitOptions withMerged(String merged) {
        return new CommitOptions(id, merged, isBeside, shapes, graphs, disabled, reverts);
    }

    public CommitOptions beside() {
        return new CommitOptions(id, merged, true, shapes, graphs, disabled, reverts);
    }

    public CommitOptions withShapes(String shapes, Collection<Node> graphs, List<String> disabled) {
        return new CommitOptions(id, merged, isBeside, shapes, List.copyOf(graphs), disabled == null ? List.of() : disabled, reverts);
    }

    // [impl->dsn~revert-link~1]
    public CommitOptions withReverts(UUID reverts) {
        return new CommitOptions(id, merged, isBeside, shapes, graphs, disabled, reverts);
    }

    public boolean isMerge() {
        return merged != null;
    }

    /** The parameters for the store. Each parameter starts with "&". */
    String parameters() {
        var text = new StringBuilder();
        if (id != null) {
            text.append("&id=").append(id);
        }
        if (merged != null) {
            text.append("&merged=").append(StoreClient.encode(merged));
        }
        if (isBeside) {
            text.append("&beside=true");
        }
        if (reverts != null) {
            text.append("&reverts=").append(reverts);
        }
        if (shapes != null) {
            text.append("&shapes=").append(StoreClient.encode(shapes)).append(StoreClient.graphParameters(graphs));
            disabled.forEach(shape -> text.append("&disable=").append(StoreClient.encode(shape)));
        }
        return text.toString();
    }
}
