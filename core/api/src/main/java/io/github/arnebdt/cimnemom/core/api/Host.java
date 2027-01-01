package io.github.arnebdt.cimnemom.core.api;

/** What the core supplies to one component at its start. */
public interface Host {

    /**
     * Register an address below /api/components/NAME.
     *
     * @param input its fields are the parameters of the address. A request must contain all of them
     */
    <I extends Record> void route(String path, Class<I> input, Route<I> route);

    void check(String name, Check check);
}
