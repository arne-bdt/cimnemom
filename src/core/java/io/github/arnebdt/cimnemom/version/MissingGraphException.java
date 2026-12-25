package io.github.arnebdt.cimnemom.version;

/** The database does not contain a graph now. For example, a different server deleted its snapshot. The changes can supply the graph again. */
public final class MissingGraphException extends IllegalStateException {

    public MissingGraphException(String message) {
        super(message);
    }
}
