package io.github.arnebdt.cimnemom.nmm.access;

/** The type of a dataset. Only {@link DatasetTypes} decides it. */
public enum DatasetType {
    /** The data has no times, and the dataset can have projects. */
    MASTER_DATA,
    /** The data has times. Only here, a workflow can calculate. */
    STUDY;

    public String text() {
        return this == STUDY ? "study" : "master data";
    }
}
