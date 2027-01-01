package io.github.arnebdt.cimnemom.core.api;

/** The address of a grid, with the same text as in the addresses of the pages, for example "today" or "study:ID". */
public record GridRef(String text) {

    @Override
    public String toString() {
        return text;
    }
}
