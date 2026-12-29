package io.github.arnebdt.cimnemom.nmm.store;

import io.github.arnebdt.cimnemom.version.Operation;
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
 * @param isLater  if true, the store can answer before the database contains the commit
 * @param operation the name of this change, if the store must save it only one time, or null
 */
public record CommitOptions(UUID id, String merged, boolean isBeside, String shapes, List<Node> graphs, List<String> disabled, UUID reverts, boolean isLater, Operation operation) {

    public static final CommitOptions NONE = new CommitOptions(null, null, false, null, List.of(), List.of(), null, false, null);

    public CommitOptions withId(UUID id) {
        return new CommitOptions(id, merged, isBeside, shapes, graphs, disabled, reverts, isLater, operation);
    }

    public CommitOptions withMerged(String merged) {
        return new CommitOptions(id, merged, isBeside, shapes, graphs, disabled, reverts, isLater, operation);
    }

    /** The operation belongs to the move of the branch. Thus a commit beside the branch does not have it. */
    public CommitOptions beside() {
        return new CommitOptions(id, merged, true, shapes, graphs, disabled, reverts, false, null);
    }

    public CommitOptions withShapes(String shapes, Collection<Node> graphs, List<String> disabled) {
        return new CommitOptions(id, merged, isBeside, shapes, List.copyOf(graphs), disabled == null ? List.of() : disabled, reverts, isLater, operation);
    }

    // [impl->dsn~revert-link~1]
    public CommitOptions withReverts(UUID reverts) {
        return new CommitOptions(id, merged, isBeside, shapes, graphs, disabled, reverts, isLater, operation);
    }

    // [impl->dsn~named-operations~1]
    public CommitOptions withOperation(Operation operation) {
        return new CommitOptions(id, merged, isBeside, shapes, graphs, disabled, reverts, isLater, operation);
    }

    /** The store saves the commit in the background. */
    // [impl->dsn~import-saving~1]
    public CommitOptions later() {
        return new CommitOptions(id, merged, isBeside, shapes, graphs, disabled, reverts, true, operation);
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
        if (isLater) {
            text.append("&save=background");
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
