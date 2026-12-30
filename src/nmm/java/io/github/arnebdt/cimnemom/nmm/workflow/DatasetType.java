package io.github.arnebdt.cimnemom.nmm.workflow;

import io.github.arnebdt.cimnemom.nmm.model.Study;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.version.Selector;

/** The type of a dataset. Only this class decides it. */
// [impl->dsn~workflow-types~2]
public enum DatasetType {
    /** The data has no times, and the dataset can have projects. */
    MASTER_DATA,
    /** The data has times. Only here, a workflow can calculate. */
    STUDY;

    public static DatasetType of(StoreClient store, String dataset) {
        return store.graphOrEmpty(dataset, store.head(dataset, Selector.MAIN), Study.GRAPH).isEmpty() ? MASTER_DATA : STUDY;
    }

    String text() {
        return this == STUDY ? "study" : "master data";
    }
}
