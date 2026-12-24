package io.github.arnebdt.cimnemom.store.query;

import de.soptim.opencgmes.cimxml.graph.FastDeltaGraph;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.DatasetState;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.DatasetGraphMapLink;
import org.apache.jena.sparql.core.Quad;
import org.apache.jena.sparql.exec.UpdateExec;
import org.apache.jena.sparql.modify.UsingList;
import org.apache.jena.sparql.modify.request.UpdateLoad;
import org.apache.jena.update.UpdateFactory;
import org.apache.jena.update.UpdateRequest;

/** Calculates the changes of a SPARQL update. The state itself does not change. */
// [impl->dsn~sparql-update~1]
public final class SparqlUpdate {

    private final UpdateRequest request;

    public SparqlUpdate(String text, String base, List<String> usingGraphs, List<String> usingNamedGraphs) {
        var using = new UsingList();
        usingGraphs.forEach(graph -> using.addUsing(NodeFactory.createURI(graph)));
        usingNamedGraphs.forEach(graph -> using.addUsingNamed(NodeFactory.createURI(graph)));
        request = UpdateFactory.read(using, new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)), base);
        // [impl->dsn~no-remote-access~1]
        if (request.getOperations().stream().anyMatch(UpdateLoad.class::isInstance)) {
            throw new VersionException(Code.INVALID, "The server does not support LOAD. Send the data to the graph store.");
        }
    }

    public Changes changes(DatasetState state, Duration timeout) {
        DatasetGraph after = new DatasetGraphMapLink(new FastDeltaGraph(state.graph(Quad.defaultGraphIRI)));
        state.graphNames().forEach(name -> after.addGraph(name, new FastDeltaGraph(state.graph(name))));
        UpdateExec.dataset(after).update(request).timeout(timeout.toMillis(), TimeUnit.MILLISECONDS).execute();
        var changes = new Changes();
        collect(state, Quad.defaultGraphIRI, after.getDefaultGraph(), changes);
        after.listGraphNodes().forEachRemaining(name -> collect(state, name, after.getGraph(name), changes));
        for (var name : state.graphNames()) {
            if (!after.containsGraph(name)) {
                changes.graphs().put(name, Changes.replace(state, name, GraphMemFactory.empty()).in(name));
            }
        }
        return changes;
    }

    private static void collect(DatasetState state, Node name, Graph graph, Changes changes) {
        var change = changes.in(name);
        if (graph instanceof FastDeltaGraph delta && delta.getBase() == state.graph(name)) {
            delta.getAdditions().forEachRemaining(change::add);
            delta.getDeletions().forEachRemaining(change::delete);
        } else {
            changes.graphs().put(name, Changes.replace(state, name, graph).in(name));
        }
    }
}
