package io.github.arnebdt.cimnemom.settings;

import java.util.List;

/** Settings that must agree with each other. */
// [impl->dsn~limit-settings~1]
public interface Compared {

    /** The service writes each of these texts into the log as a warning. Its start continues, because an earlier version accepted these values. */
    default List<String> disagreements() {
        return List.of();
    }
}
