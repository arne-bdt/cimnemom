package io.github.arnebdt.cimnemom.core.api;

/** Answers a request of the pages of a component. */
@FunctionalInterface
public interface Route<I extends Record> {

    /** @param grids the data that both the component and the person can use */
    Record answer(I input, Grids grids) throws Exception;
}
