package io.github.arnebdt.cimnemom.store.query;

import de.soptim.opencgmes.cimxml.graph.FastDeltaGraph;
import io.github.arnebdt.cimnemom.text.SparqlTexts;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.DatasetState;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.sparql.core.Quad;
import org.apache.jena.sparql.exec.UpdateExec;
import org.apache.jena.sparql.modify.UsingList;
import org.apache.jena.sparql.modify.request.UpdateLoad;
import org.apache.jena.update.UpdateRequest;

/** Calculates the changes of a SPARQL update. The state itself does not change. */
// [impl->dsn~sparql-update~1]
public final class SparqlUpdate {

    private final UpdateRequest request;

    public SparqlUpdate(String text, String base, List<String> usingGraphs, List<String> usingNamedGraphs, Parameters parameters) {
        var using = new UsingList();
        usingGraphs.forEach(graph -> using.addUsing(NodeFactory.createURI(graph)));
        usingNamedGraphs.forEach(graph -> using.addUsingNamed(NodeFactory.createURI(graph)));
        var update = SparqlTexts.update(text, base);
        update.forEach(operation -> UsingList.modifyUpdateForUsingList(operation, using));
        request = parameters.apply(update);
        // [impl->dsn~no-remote-access~1]
        if (request.getOperations().stream().anyMatch(UpdateLoad.class::isInstance)) {
            throw new VersionException(Code.INVALID, "The server does not support LOAD. Send the data to the graph store.");
        }
    }

    public Changes changes(DatasetState state, View view, Duration timeout) {
        var after = ViewDataset.of(view, state, NewData::new);
        // An operation such as MOVE can put a different graph below a name. Only an original graph knows its changes.
        var originals = new HashMap<Node, Graph>();
        after.storedNames().forEach(name -> originals.put(name, after.storedGraph(name)));
        originals.put(Quad.defaultGraphIRI, after.getDefaultGraph());
        UpdateExec.dataset(after).update(request).set(WatchedExecutor.KEEPS_ROWS, true).timeout(timeout.toMillis(), TimeUnit.MILLISECONDS).execute();
        var changes = new Changes();
        if (view.canRead(Quad.defaultGraphIRI)) {
            collect(state, Quad.defaultGraphIRI, after.getDefaultGraph(), originals, changes);
        }
        var names = after.storedNames();
        names.forEach(name -> collect(state, name, after.storedGraph(name), originals, changes));
        for (var name : state.graphNames()) {
            // The dataset does not contain the graphs that the user cannot read.
            if (!names.contains(name) && view.canRead(name)) {
                changes.graphs().put(name, Changes.replace(state, name, GraphMemFactory.empty()).in(name));
            }
        }
        return changes;
    }

    /** Tells the watch about the new statements. */
    // [impl->dsn~query-memory~1]
    private static final class NewData extends FastDeltaGraph {
        private final QueryWatch.Work work = QueryWatch.work();

        NewData(Graph base) {
            super(base);
        }

        @Override
        public void performAdd(Triple triple) {
            work.keep(triple);
            super.performAdd(triple);
        }
    }

    private static void collect(DatasetState state, Node name, Graph graph, Map<Node, Graph> originals, Changes changes) {
        var change = changes.in(name);
        if (graph instanceof FastDeltaGraph delta && delta == originals.get(name)) {
            delta.getAdditions().forEachRemaining(change::add);
            delta.getDeletions().forEachRemaining(change::delete);
        } else {
            changes.graphs().put(name, Changes.replace(state, name, graph).in(name));
        }
    }
}
