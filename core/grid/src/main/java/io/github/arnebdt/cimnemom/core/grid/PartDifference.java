package io.github.arnebdt.cimnemom.core.grid;

import io.github.arnebdt.cimnemom.core.api.Part;
import org.apache.jena.graph.Graph;

/** The statements that one part gets and loses in one period. Thus a new part with a million statements is one item. */
record PartDifference(Part part, Period period, Graph added, Graph removed) {
}
