package io.github.arnebdt.cimnemom.version;

import java.time.Instant;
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
        /** The unsaved work needs more space than the limit of the server. */
        NO_SPACE,
        /** A newer attempt of the same operation exists, or the operation is complete. */
        OLD_ATTEMPT,
        /** The import that must come before this one failed, or the server does not know it. */
        IMPORT_BEFORE,
        /** The data has a profile that the dataset must not contain, or nobody decided about the profile. */
        WRONG_PROFILE,
        /** The data applies only later, and the client does not want it now. */
        LATER_TIME
    }

    /**
     * One property that two sides changed in different ways. Without a predicate, the conflict applies to the complete object. Without a
     * subject, it applies to the complete graph.
     */
    public record Conflict(String graph, String subject, String predicate) {
    }

    /**
     * The problem of one file.
     *
     * @param file  the name of the file, or null
     * @param model the identifier of its model, or null
     * @param scenarioTime the time in its header, if it is the cause, or null
     */
    // [impl->dsn~import-problems~3]
    public record FileProblem(String file, String model, Code code, String message, Instant scenarioTime) {
        public FileProblem(String file, String model, Code code, String message) {
            this(file, model, code, message, null);
        }
    }

    /**
     * The number of files with the same profile in a request.
     *
     * @param inMasterData true if the master data can contain the profile, or null if nobody decided
     * @param firstTime the earliest scenario time in the headers, or null if no header contains one
     * @param lastTime  the latest scenario time, or null
     */
    // [impl->dsn~master-data-wrong-files~6]
    public record ProfileFiles(String profile, Boolean inMasterData, int files, Instant firstTime, Instant lastTime) {
    }

    private final Code code;
    private final transient List<Conflict> conflicts;
    private final UUID start;
    private final transient List<FileProblem> problems;
    private final transient List<ProfileFiles> profiles;

    public VersionException(Code code, String message) {
        this(code, message, List.of());
    }

    public VersionException(Code code, String message, List<Conflict> conflicts) {
        this(code, message, conflicts, null);
    }

    private VersionException(Code code, String message, List<Conflict> conflicts, UUID start) {
        this(code, message, conflicts, start, List.of(), List.of());
    }

    private VersionException(Code code, String message, List<Conflict> conflicts, UUID start, List<FileProblem> problems, List<ProfileFiles> profiles) {
        super(message);
        this.code = code;
        this.conflicts = conflicts;
        this.start = start;
        this.problems = problems;
        this.profiles = profiles;
    }

    /**
     * The same error, with the problems of all files. This is the first one of them.
     *
     * @param number the number of files or models in the request
     * @param type   what the number counts: "file" or "model"
     */
    // [impl->dsn~import-problems~3]
    public VersionException withProblems(int number, String type, List<FileProblem> all) {
        return withProblems(number, type, all, List.of());
    }

    /** @param profiles all profiles of the request, if they are the cause */
    public VersionException withProblems(int number, String type, List<FileProblem> all, List<ProfileFiles> profiles) {
        var first = all.getFirst();
        var name = first.file() != null ? first.file() : first.model();
        return new VersionException(code, all.size() + " of " + number + " " + type + (all.size() == 1 ? "s has a problem. " : "s have a problem. The first one is ")
                + (name == null ? "" : name + ": ") + first.message(), conflicts, start, all, profiles);
    }

    /** The problems of all files, or an empty list if this is not an error of files. */
    public List<FileProblem> fileProblems() {
        return problems;
    }

    /** The profiles of the request, or an empty list if they are not the cause. */
    public List<ProfileFiles> profiles() {
        return profiles;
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
