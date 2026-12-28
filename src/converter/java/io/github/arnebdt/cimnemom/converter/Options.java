package io.github.arnebdt.cimnemom.converter;

/**
 * The choices of a conversion.
 *
 * @param connectivityNodes true: a file in version 3.0 gets connectivity nodes, as each export to others needs them.
 *                          false: the working data of a bus-branch grid contains none
 */
public record Options(boolean connectivityNodes) {
    /** For the working data. */
    public static final Options WORKING_DATA = new Options(false);
    /** For files in version 3.0 that go to others. */
    public static final Options EXCHANGE = new Options(true);

    String text() {
        return connectivityNodes ? "nodes" : "no nodes";
    }
}
