package io.github.arnebdt.cimnemom.store.log;

import io.github.arnebdt.cimnemom.version.Commit;
import java.time.Instant;
import java.util.UUID;

/**
 * One change of a dataset: a branch or a tag points to a commit. The commit can be new.
 *
 * @param commit the new commit, or null if the event only moves a name
 * @param target the commit that the branch or tag points to, or null if the event deletes it
 */
public record Event(Type type, String name, UUID target, Commit commit, Instant time, String author) {

    public enum Type { BRANCH, TAG }
}
