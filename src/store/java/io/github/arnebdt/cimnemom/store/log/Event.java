package io.github.arnebdt.cimnemom.store.log;

import io.github.arnebdt.cimnemom.version.Commit;
import java.time.Instant;
import java.util.UUID;

/**
 * One change of a dataset: a branch or a tag points to a commit, or there is a new commit beside the branches. The commit can be new.
 *
 * @param commit the new commit, or null if the event only moves a name
 * @param target the commit that the branch or tag points to, or null if the event deletes it
 */
public record Event(Type type, String name, UUID target, Commit commit, Instant time, String author) {

    /** Test if the event makes a branch, or moves it to a commit that exists. */
    boolean namesBranch(long number) {
        return type == Type.BRANCH && target != null && (commit == null || number == 1);
    }

    boolean deletesBranch() {
        return type != Type.TAG && type != Type.COMMIT && target == null;
    }

    public enum Type {
        BRANCH, TAG,
        /** A new commit beside the branches. No name points to it. */
        COMMIT,
        /** A client deleted a branch and all commits that only this branch contains. */
        PURGE
    }
}
