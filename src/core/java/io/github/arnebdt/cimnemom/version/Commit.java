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
 */
public record Commit(UUID id, List<UUID> parents, Instant time, String author, String message,
                     List<String> graphs, @JsonInclude(JsonInclude.Include.NON_NULL) Long additions,
                     @JsonInclude(JsonInclude.Include.NON_NULL) Long deletions) {

    /** The name of the default graph in the list of the graphs. */
    public static final String DEFAULT_GRAPH = "default";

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
