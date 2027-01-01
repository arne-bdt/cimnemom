package io.github.arnebdt.cimnemom.core.grid;

import io.github.arnebdt.cimnemom.core.api.Part;

/** Tells what a person or a component can do with a part. {@link Access} is the only place that asks. */
@FunctionalInterface
public interface Permissions {

    enum Right {
        READ, CHANGE
    }

    boolean may(String who, Right right, Part part);
}
