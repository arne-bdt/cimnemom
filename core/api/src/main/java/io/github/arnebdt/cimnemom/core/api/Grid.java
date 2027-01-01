package io.github.arnebdt.cimnemom.core.api;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.apache.jena.graph.Node;
import org.apache.jena.sparql.core.DatasetGraph;

/** One state of the master data, a project, a study or a draft. It never changes. */
public interface Grid {

    /** The address of exactly this state. */
    GridRef ref();

    List<Entry> entries();

    /** The versions that a calculation used for this entry. The set is empty if the entry is not a result. */
    Set<UUID> inputs(Entry result);

    /** The grid at one time. It has a maximum of one entry for each part. */
    Grid at(Instant time);

    /** All data for SPARQL, with one named graph for each version. Its name is "urn:uuid:" and the identifier of the version. */
    DatasetGraph data();

    /** What is different in the other grid, with one item for each part and period. */
    List<Difference> compare(Grid other);

    /** The changes until this state. The newest one is the first one. */
    List<Change> history();

    /** The newest change that gave this property of the object its present value. Empty if the value is the same since the object exists. */
    Optional<Change> lastChange(Node object, Node property);
}
