package io.github.arnebdt.cimnemom.version;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * One version of a dataset. The changes are relative to the first parent.
 *
 * @param graphs the names of the graphs that the commit changed
 */
public record Commit(UUID id, List<UUID> parents, Instant time, String author, String message,
                     List<String> graphs, long additions, long deletions) {

    /** Who makes a commit, and why. */
    public record Info(String author, String message) {
        public Info {
            author = author == null || author.isBlank() ? "anonymous" : author.strip();
            message = message == null ? "" : message.strip();
        }
    }
}
