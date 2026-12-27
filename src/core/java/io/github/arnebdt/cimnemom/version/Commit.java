package io.github.arnebdt.cimnemom.version;

import io.github.arnebdt.cimnemom.version.VersionException.Code;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * One version of a dataset. The changes are relative to the first parent.
 *
 * @param graphs    the names of the graphs that the commit changed
 * @param additions the number of new statements, or null if the user cannot see all graphs
 * @param deletions the number of deleted statements, or null if the user cannot see all graphs
 * @param objects   the number of the changed objects, or null if the store did not count them
 * @param reverts   the commit whose changes this commit cancels, or null
 */
// [impl->dsn~commit-summary~1]
// [impl->dsn~revert-link~1]
public record Commit(UUID id, List<UUID> parents, Instant time, String author, String message,
                     List<String> graphs, @JsonInclude(JsonInclude.Include.NON_NULL) Long additions,
                     @JsonInclude(JsonInclude.Include.NON_NULL) Long deletions,
                     @JsonInclude(JsonInclude.Include.NON_NULL) List<ObjectCount> objects,
                     @JsonInclude(JsonInclude.Include.NON_NULL) UUID reverts) {

    /** The name of the default graph in the list of the graphs. */
    public static final String DEFAULT_GRAPH = "default";

    /**
     * The number of the objects that a commit changed. An object is a subject in one graph.
     *
     * @param type the class of the objects, or null if they have none or if the entry is for all objects of the graph
     */
    public record ObjectCount(String graph, @JsonInclude(JsonInclude.Include.NON_NULL) String type, long added, long changed, long deleted) {
    }

    /** Who makes a commit, and why. */
    public record Info(String author, String message) {
        public Info {
            author = author == null || author.isBlank() ? "anonymous" : author.strip();
            message = message == null ? "" : message.strip();
            check("author", author, 200);
            check("message", message, 5000);
        }

        /** PostgreSQL cannot store the character with the code 0. A longer text does not fit into an HTTP header. */
        private static void check(String name, String text, int limit) {
            if (text.length() > limit || text.indexOf('\0') >= 0) {
                throw new VersionException(Code.INVALID, "The " + name + " can contain a maximum of " + limit
                        + " characters, and not the character with the code 0.");
            }
        }
    }
}
