package io.github.arnebdt.cimnemom.version;

import java.util.List;

/** A request that the version store cannot do. The code tells a client the cause. */
public class VersionException extends RuntimeException {

    /** The cause. */
    public enum Code {
        NOT_FOUND, INVALID, EXISTS, PRECONDITION_FAILED, MERGE_CONFLICT, MODEL_CONFLICT, TOO_LARGE,
        /** A user must load the branch first. */
        NOT_LOADED,
        /** The user does not have the permission. */
        FORBIDDEN
    }

    /** One property that two sides changed in different ways. Without a subject, one side deleted the full graph. */
    public record Conflict(String graph, String subject, String predicate) {
    }

    private final Code code;
    private final transient List<Conflict> conflicts;

    public VersionException(Code code, String message) {
        this(code, message, List.of());
    }

    public VersionException(Code code, String message, List<Conflict> conflicts) {
        super(message);
        this.code = code;
        this.conflicts = conflicts;
    }

    public Code code() {
        return code;
    }

    public List<Conflict> conflicts() {
        return conflicts;
    }
}
