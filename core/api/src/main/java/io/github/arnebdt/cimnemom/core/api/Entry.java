package io.github.arnebdt.cimnemom.core.api;

import java.util.UUID;

/** One line of a grid: this version of the part applies in this period. */
public record Entry(Part part, Period period, UUID version) {
}
