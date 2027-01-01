package io.github.arnebdt.cimnemom.core.api;

import java.util.List;

/** Examines a grid before a save. It only reads, and it can operate in many threads. */
@FunctionalInterface
public interface Check {

    /**
     * @param before the saved grid at one time
     * @param after  the same grid with the change
     * @return only what the change makes wrong. A problem that the saved grid already has is not a finding
     */
    List<Finding> examine(Grid before, Grid after);
}
