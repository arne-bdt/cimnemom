package io.github.arnebdt.cimnemom.core.api;

import org.apache.jena.graph.Graph;

/** The statements that one part gets and loses in one period. The parameters of {@link Draft#edit} have the same form. */
public record Difference(Part part, Period period, Graph added, Graph removed) {
}
