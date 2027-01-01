package io.github.arnebdt.cimnemom.store.query;

import io.github.arnebdt.cimnemom.version.DatasetState;
import io.github.arnebdt.cimnemom.web.Access;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.UnaryOperator;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.sparql.core.DatasetGraphMapLink;
import org.apache.jena.sparql.core.Quad;

/** A dataset with the names of a {@link View}. A change of a stored graph is visible in the view immediately. */
final class ViewDataset extends DatasetGraphMapLink {

    private final View view;
    private final DatasetState state;

    private ViewDataset(View view, DatasetState state, Graph defaultGraph) {
        super(defaultGraph);
        this.view = view;
        this.state = state;
    }

    /** @param copy makes the graph of the dataset from the graph of the state */
    static ViewDataset of(View view, DatasetState state, UnaryOperator<Graph> copy) {
        var dataset = new ViewDataset(view, state,
                view.canRead(Quad.defaultGraphIRI) ? copy.apply(state.graph(Quad.defaultGraphIRI)) : new DeniedGraph(Quad.defaultGraphIRI));
        state.graphNames().stream().filter(view::canRead).forEach(name -> dataset.store(name, copy.apply(state.graph(name))));
        return dataset;
    }

    private void store(Node name, Graph graph) {
        super.addGraph(name, graph);
    }

    /** The names of the graphs that contain data. */
    Set<Node> storedNames() {
        var names = new LinkedHashSet<Node>();
        super.listGraphNodes().forEachRemaining(names::add);
        return names;
    }

    Graph storedGraph(Node name) {
        return super.getGraph(name);
    }

    @Override
    public Iterator<Node> listGraphNodes() {
        var names = new LinkedHashSet<Node>();
        view.names().forEach(name -> {
            if (!getGraph(name).isEmpty()) {
                names.add(name);
            }
        });
        super.listGraphNodes().forEachRemaining(name -> {
            if (!view.isHidden(name)) {
                names.add(name);
            }
        });
        return names.iterator();
    }

    @Override
    public boolean containsGraph(Node name) {
        return view.isName(name) ? !getGraph(name).isEmpty() : super.containsGraph(name);
    }

    @Override
    public Graph getGraph(Node name) {
        if (Quad.isDefaultGraph(name) || !view.isName(name)) {
            return Quad.isDefaultGraph(name) || Quad.isUnionGraph(name) || view.canRead(name) ? super.getGraph(name) : new DeniedGraph(name);
        }
        var parts = view.parts(name);
        if (parts.isEmpty()) {
            // Nobody can change this graph, because nobody stores it.
            return new UnionGraph(name, List.of(view.more(name)), null);
        }
        var graphs = new ArrayList<>(parts.stream().map(part -> part.commit() == null ? storedGraph(part.graph()) : view.graph(state, part)).toList());
        if (!view.more(name).isEmpty()) {
            graphs.add(view.more(name));
            return new UnionGraph(name, graphs, null);
        }
        boolean isNewest = parts.stream().allMatch(part -> part.commit() == null);
        return new UnionGraph(name, graphs, isNewest ? graphs : null);
    }

    @Override
    public void addGraph(Node name, Graph graph) {
        super.addGraph(permitted(view.target(name)), graph);
    }

    @Override
    public void removeGraph(Node name) {
        view.targets(name).forEach(graph -> super.removeGraph(permitted(graph)));
    }

    private Node permitted(Node graph) {
        if (!view.canRead(graph)) {
            throw Access.denied(graph);
        }
        return graph;
    }
}
