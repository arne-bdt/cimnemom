package io.github.arnebdt.cimnemom.store.query;

import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.DatasetState;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.web.Access;
import io.github.arnebdt.cimnemom.web.ViewHeader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.riot.RiotException;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.DatasetGraphFactory;
import org.apache.jena.sparql.core.DatasetGraphReadOnly;
import org.apache.jena.sparql.core.Quad;

/**
 * Names for graphs, for one request. A name can show more than one stored graph, also from different commits.
 *
 * <p>A list of all graphs contains the names of the view. It does not contain the stored graphs that the view hides. A client
 * that knows the name of such a graph can use it nevertheless. This is not true for a graph that the {@link Access} hides.
 */
// [impl->dsn~views~1]
public final class View {

    public static final View NONE = new View(Map.of(), List.of(), DatasetGraphFactory.empty(), id -> DatasetState.EMPTY, Access.ALL);

    /** One stored graph. The commit is null if the graph comes from the commit of the request. */
    record Part(Node graph, UUID commit) {
    }

    private final Map<Node, List<Part>> names;
    private final List<String> hidden;
    /** Graphs that only the view contains. */
    private final DatasetGraph more;
    private final Function<UUID, DatasetState> states;
    private final Access access;

    private View(Map<Node, List<Part>> names, List<String> hidden, DatasetGraph more, Function<UUID, DatasetState> states, Access access) {
        this.names = names;
        this.hidden = hidden;
        this.more = more;
        this.states = states;
        this.access = access;
    }

    /**
     * Read the view of a request.
     *
     * @param header the value of the HTTP header, or null
     * @param access what the user can do
     * @param states finds the state of a commit
     */
    public static View of(String header, Access access, Function<UUID, DatasetState> states) {
        if (header == null) {
            return access.isAll() ? NONE : new View(Map.of(), List.of(), DatasetGraphFactory.empty(), states, access);
        }
        var content = ViewHeader.decode(header);
        var names = new LinkedHashMap<Node, List<Part>>();
        content.graphs().forEach((name, parts) -> names.put(NodeFactory.createURI(name),
                parts.stream().map(part -> new Part(NodeFactory.createURI(part.graph()), part.commit())).toList()));
        var more = DatasetGraphFactory.create();
        try {
            RDFParser.fromString(content.data(), Lang.NQUADS).parse(more);
        } catch (RiotException e) {
            throw new VersionException(Code.INVALID, "The data of the view is not correct: " + e.getMessage());
        }
        var loaded = new HashMap<UUID, DatasetState>();
        return new View(names, content.hidden(), more, id -> loaded.computeIfAbsent(id, states), access);
    }

    boolean isEmpty() {
        return names.isEmpty() && hidden.isEmpty() && more.isEmpty() && access.isAll();
    }

    boolean isName(Node graph) {
        // Each dataset contains a default graph. Nobody can give it a different meaning.
        return !Quad.isDefaultGraph(graph) && (names.containsKey(graph) || more.containsGraph(graph));
    }

    Iterable<Node> names() {
        var all = new ArrayList<>(names.keySet());
        more.listGraphNodes().forEachRemaining(all::add);
        return all;
    }

    boolean canRead(Node graph) {
        return access.canRead(graph);
    }

    boolean isHidden(Node graph) {
        return graph.isURI() && hidden.stream().anyMatch(graph.getURI()::startsWith);
    }

    List<Part> parts(Node name) {
        return names.getOrDefault(name, List.of());
    }

    Graph more(Node name) {
        return more.getGraph(name);
    }

    Graph graph(DatasetState state, Part part) {
        access.requireRead(part.graph());
        return part.commit() == null ? state.graph(part.graph()) : states.apply(part.commit()).graph(part.graph());
    }

    /** The graphs that a name shows. The result is empty if there is no such graph. */
    public List<Graph> graphs(DatasetState state, Node name) {
        if (names.containsKey(name)) {
            var graphs = new ArrayList<>(parts(name).stream().map(part -> graph(state, part)).toList());
            if (more.containsGraph(name)) {
                graphs.add(more.getGraph(name));
            }
            return graphs;
        }
        if (!Quad.isDefaultGraph(name) && more.containsGraph(name)) {
            return List.of(more.getGraph(name));
        }
        access.requireRead(name);
        return Quad.isDefaultGraph(name) || state.contains(name) ? List.of(state.graph(name)) : List.of();
    }

    /** One graph with the statements of all graphs, each of them one time. */
    public static Graph union(List<Graph> graphs) {
        return graphs.size() == 1 ? graphs.getFirst() : new UnionGraph(NodeFactory.createURI("urn:x-arq:UnionGraph"), graphs, null);
    }

    /** The dataset for queries. Nobody can change it. */
    public DatasetGraph dataset(DatasetState state) {
        return isEmpty() ? state.asDataset() : new DatasetGraphReadOnly(ViewDataset.of(this, state, graph -> graph));
    }

    /** The stored graph that a change of a name applies to. */
    public Node target(Node name) {
        if (!isName(name)) {
            access.requireRead(name);
            return name;
        }
        if (parts(name).size() != 1 || parts(name).getFirst().commit() != null || more.containsGraph(name)) {
            throw notWritable(name);
        }
        access.requireRead(parts(name).getFirst().graph());
        return parts(name).getFirst().graph();
    }

    /** The stored graphs that a client can delete with a name. */
    public List<Node> targets(Node name) {
        if (!isName(name)) {
            access.requireRead(name);
            return List.of(name);
        }
        if (parts(name).isEmpty() || more.containsGraph(name) || parts(name).stream().anyMatch(part -> part.commit() != null)) {
            throw notWritable(name);
        }
        parts(name).forEach(part -> access.requireRead(part.graph()));
        return parts(name).stream().map(Part::graph).toList();
    }

    /** The changes that replace the content of a name. */
    public Changes replace(DatasetState state, Node name, Graph content) {
        return Changes.replace(state, target(name), content);
    }

    /** The changes that delete all statements of a name. */
    public Changes delete(DatasetState state, Node name) {
        var changes = new Changes();
        for (var graph : targets(name)) {
            if (state.contains(graph)) {
                changes.graphs().putAll(Changes.replace(state, graph, GraphMemFactory.empty()).graphs());
            }
        }
        return changes;
    }

    static VersionException notWritable(Node name) {
        return new VersionException(Code.INVALID, "You cannot change the graph " + name + " in this context, because it shows more than one "
                + "stored graph, or data from an earlier commit. Select the data of one authority, or use the name of the stored graph.");
    }
}
