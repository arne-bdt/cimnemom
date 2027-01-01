package io.github.arnebdt.cimnemom.core.api;

/** The only entry to all data. It always belongs to one caller, and supplies only what this caller can read. */
public interface Grids {

    /** @throws java.util.NoSuchElementException if the grid does not exist, or if the caller cannot read it */
    Grid open(GridRef ref);

    Draft change(GridRef ref);

    Draft change(NewProject project);

    Draft change(NewStudy study);
}
