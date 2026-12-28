package io.github.arnebdt.cimnemom.version;

import java.util.List;
import java.util.UUID;

/** A request that the version store cannot do. The code tells a client the cause. */
public class VersionException extends RuntimeException {

    /** The cause. */
    public enum Code {
        NOT_FOUND, INVALID, EXISTS, PRECONDITION_FAILED, MERGE_CONFLICT, MODEL_CONFLICT, TOO_LARGE,
        /** A user must load the branch first. */
        NOT_LOADED,
        /** The user does not have the permission. */
        FORBIDDEN,
        /** Somebody has unsaved work that needs the data. */
        IN_USE,
        /** The server has too much work now. */
        BUSY,
        /** The user has too much open work. */
        TOO_MANY,
        /** A newer attempt of the same operation exists, or the operation is complete. */
        OLD_ATTEMPT
    }

    /**
     * One property that two sides changed in different ways. Without a predicate, the conflict applies to the complete object. Without a
     * subject, it applies to the complete graph.
     */
    public record Conflict(String graph, String subject, String predicate) {
    }

    private final Code code;
    private final transient List<Conflict> conflicts;
    private final UUID start;

    public VersionException(Code code, String message) {
        this(code, message, List.of());
    }

    public VersionException(Code code, String message, List<Conflict> conflicts) {
        this(code, message, conflicts, null);
    }

    private VersionException(Code code, String message, List<Conflict> conflicts, UUID start) {
        super(message);
        this.code = code;
        this.conflicts = conflicts;
        this.start = start;
    }

    /** @param start the commit at which a client can make a branch to combine the changes, or null */
    public static VersionException combinable(String message, UUID start) {
        return new VersionException(Code.MODEL_CONFLICT, message, List.of(), start);
    }

    public Code code() {
        return code;
    }

    public List<Conflict> conflicts() {
        return conflicts;
    }

    /** The commit at which a client can make a branch to combine the changes, or null. */
    public UUID start() {
        return start;
    }
}
