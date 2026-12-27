package io.github.arnebdt.cimnemom.version;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.util.List;

/**
 * What a client decides about a part of a revert. The names are the same as in a {@link VersionException.Conflict}.
 *
 * @param graph     the name of the graph
 * @param subject   the object, or null for the complete graph
 * @param predicate the property, or null for the complete object
 */
// [impl->dsn~revert-choices~1]
public record RevertChoice(String graph, String subject, String predicate, Keep keep) {

    /** The data that stays. */
    public enum Keep {
        /** The present data. */
        NOW,
        /** The data from before the reverted commit. */
        BEFORE
    }

    /** The choices of a request. Without the member, there are none. */
    public static List<RevertChoice> of(List<RevertChoice> choices) {
        if (choices == null) {
            return List.of();
        }
        for (var choice : choices) {
            if (choice == null || choice.graph() == null || choice.keep() == null || choice.subject() == null && choice.predicate() != null) {
                throw new VersionException(Code.INVALID, "Each choice needs the members graph and keep. The member predicate also needs the member subject.");
            }
        }
        return choices;
    }

    /** Tell if the choice applies to a complete graph. */
    @JsonIgnore
    public boolean isForGraph() {
        return subject == null;
    }

    /** The name of the data for a message. */
    public String name() {
        return graph + (subject == null ? "" : " " + subject) + (predicate == null ? "" : " " + predicate);
    }
}
