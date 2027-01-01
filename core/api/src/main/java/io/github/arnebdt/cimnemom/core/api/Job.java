package io.github.arnebdt.cimnemom.core.api;

/** Work that continues after the answer to the request. The system saves its input and its result as JSON. */
@FunctionalInterface
public interface Job<I extends Record> {

    Record run(I input, Work work) throws Exception;
}
