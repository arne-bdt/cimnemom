package io.github.arnebdt.cimnemom.nmm.move;

import io.github.arnebdt.cimnemom.nmm.store.ObjectReader;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;

/** Reads the statements of one move, and stops if there are too many. Thus one request cannot use all memory. */
// [impl->dsn~move-limits~2]
final class Budget {

    private final ObjectReader reader;
    private final int maximum;
    private int used;

    Budget(ObjectReader reader, int maximum) {
        this.reader = reader;
        this.maximum = maximum;
    }

    /** @param query a CONSTRUCT query. The text %s stands for the objects. */
    List<Triple> construct(Collection<Node> objects, String query) {
        return count(reader.construct(objects, query + " LIMIT " + (maximum - used + 1)));
    }

    /** @param query a complete CONSTRUCT query */
    List<Triple> construct(String query) {
        return count(reader.store().construct(reader.dataset(), reader.commit(), query + " LIMIT " + (maximum - used + 1)).stream().toList());
    }

    /**
     * Find data in some graphs.
     *
     * @param pattern the pattern for one graph
     */
    List<Triple> construct(Collection<Node> objects, Collection<Node> graphs, String template, String pattern) {
        return graphs.isEmpty() || objects.isEmpty() ? new ArrayList<>()
                : construct(objects, "CONSTRUCT { " + template + " } { VALUES ?g { " + ObjectReader.values(graphs) + " } GRAPH ?g { " + pattern + " } }");
    }

    /** All statements about some objects in each graph, also about their blank nodes. */
    Map<Node, List<Triple>> complete(Collection<Node> graphs, Collection<Node> objects) {
        var found = reader.complete(graphs, objects, maximum - used + 1);
        found.values().forEach(this::count);
        return found;
    }

    private List<Triple> count(List<Triple> found) {
        used += found.size();
        if (used > maximum) {
            throw new VersionException(Code.TOO_LARGE, "This move needs more than " + maximum + " statements. Select fewer objects, or increase the setting nmm.moves.max-statements.");
        }
        return found;
    }
}
