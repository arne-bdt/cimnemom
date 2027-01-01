package io.github.arnebdt.cimnemom.nmm.model;

import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.util.stream.Stream;

/** The type of a dataset. Only the class DatasetTypes decides it. */
public enum DatasetType {
    /** The data has no times, and the dataset can have projects. */
    MASTER_DATA,
    /** The data has times. Only here, a workflow can calculate. */
    STUDY;

    /** Read the name in a request, or null. The error of the framework would not name the permitted values. */
    public static DatasetType of(String name) {
        return Stream.of(values()).filter(type -> type.name().equals(name)).findFirst()
                .orElseThrow(() -> new VersionException(Code.INVALID, (name == null ? "The parameter type is missing." : "This is not a type of a dataset: " + name + ".") + " Use MASTER_DATA or STUDY."));
    }

    public String text() {
        return this == STUDY ? "study" : "master data";
    }
}
