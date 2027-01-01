package io.github.arnebdt.cimnemom.core.api;

import java.time.Instant;
import java.util.Optional;
import org.apache.jena.graph.Node;
import org.apache.jena.sparql.core.DatasetGraph;

/** One state of a study, or a study with an unsaved change. It never changes, and it contains only what the caller can read. */
public interface Grid {

    /** The grid at one time. It has a maximum of one graph for each part. */
    Grid at(Instant time);

    /** All data for SPARQL, with one named graph for each version. Its name is "urn:uuid:" and the identifier of the version. */
    DatasetGraph data();

    /** The newest change that gave this property of the object its present value. Empty if the value is the same since the object exists. */
    Optional<Change> lastChange(Node object, Node property);
}
