package io.github.arnebdt.cimnemom.settings;

import java.util.List;
import org.springframework.util.unit.DataSize;

/** Settings that must agree with each other. */
// [impl->dsn~limit-settings~1]
public interface Compared {

    /** The service writes each of these texts into the log as a warning. Its start continues, because an earlier version accepted these values. */
    default List<String> disagreements() {
        return List.of();
    }

    /** The part of the Java memory that these settings permit for one purpose. The parts together must leave memory for the data and for other work. */
    default DataSize memory() {
        return DataSize.ofBytes(0);
    }
}
