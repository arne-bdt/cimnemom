package io.github.arnebdt.cimnemom.nmm.workflow;

import io.github.arnebdt.cimnemom.nmm.model.Scenario;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.version.Selector;

/** The type of a dataset. Only this class decides it. */
// [impl->dsn~workflow-types~1]
public enum DatasetType {
    /** The data has no times, and the dataset can have projects. */
    MASTER_DATA,
    /** The data has times. Only here, a workflow can calculate. */
    SCENARIO;

    public static DatasetType of(StoreClient store, String dataset) {
        return store.graphOrEmpty(dataset, store.head(dataset, Selector.MAIN), Scenario.GRAPH).isEmpty() ? MASTER_DATA : SCENARIO;
    }

    String text() {
        return this == SCENARIO ? "scenario" : "master data";
    }
}
