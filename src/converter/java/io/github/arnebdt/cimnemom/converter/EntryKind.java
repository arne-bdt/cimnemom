package io.github.arnebdt.cimnemom.converter;

/** The kinds of entries in a record. The most important ones for a user come first. */
public enum EntryKind {
    /** The target version has no place for the value. */
    LOST("lost"),
    /** The target version needs a value, and the converter did not make one. */
    MISSING("missing"),
    /** The rules do not know the name. The converter copied the data. */
    UNKNOWN("unknown"),
    /** The converter copied the data, but the rules for it are not complete. */
    UNSUPPORTED("unsupported"),
    /** The converter copied the data, but the output possibly violates a rule of its version. */
    WARNING("warning"),
    /** The converter used a value that the source does not contain. */
    ASSUMED("assumed"),
    /** A value, a class or a name is different. */
    CHANGED("changed"),
    /** A value is in a different file or at a different object. */
    MOVED("moved"),
    /** A new object. */
    ADDED("added");

    private final String text;

    EntryKind(String text) {
        this.text = text;
    }

    @com.fasterxml.jackson.annotation.JsonValue
    @Override
    public String toString() {
        return text;
    }
}
