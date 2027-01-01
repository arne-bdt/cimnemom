package io.github.arnebdt.cimnemom.nmm.model;

import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.State;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.util.Map;
import java.util.TreeMap;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.sparql.graph.GraphFactory;

/**
 * The types of the profiles. They are in a graph of the dataset, thus each version has its own.
 *
 * @param profiles the types, by the short names of the profiles
 */
// [impl->dsn~profile-types~5]
public record ProfileTypes(Map<String, ProfileType> profiles) {

    public static final Node GRAPH = NodeFactory.createURI("cgmes:profile-types");
    public static final ProfileTypes NONE = new ProfileTypes(Map.of());
    private static final Node TYPE = WorkingData.property("profileType");

    public static ProfileTypes of(Map<String, String> profiles) {
        var types = new TreeMap<String, ProfileType>();
        profiles.forEach((profile, text) -> types.put(profile, ProfileType.of(text)));
        return new ProfileTypes(types);
    }

    /**
     * Read the graph with the types. A profile with an unknown text has no type. An error here would make the complete branch unusable, and nobody
     * could replace the text.
     */
    public static ProfileTypes of(Graph graph) {
        var profiles = new TreeMap<String, ProfileType>();
        graph.find(Node.ANY, TYPE, Node.ANY).forEach(t -> ProfileType.find(WorkingData.text(t.getObject()))
                .ifPresent(type -> profiles.put(t.getSubject().toString().replaceFirst("^" + Schemas.START, ""), type)));
        return new ProfileTypes(profiles);
    }

    /**
     * The types after a change.
     *
     * @throws VersionException if the change, for example SPARQL Update, writes an unknown text or a second type for a profile
     */
    public static ProfileTypes after(State state, Changes changes) {
        var change = changes.graphs().get(GRAPH);
        if (change == null) {
            return of(state.graph(GRAPH));
        }
        var graph = GraphFactory.createDefaultGraph();
        state.graph(GRAPH).find().filterDrop(change.deletions()::contains).forEach(graph::add);
        change.additions().forEach(graph::add);
        change.additions().stream().filter(t -> t.getPredicate().equals(TYPE)).forEach(t -> {
            ProfileType.of(WorkingData.text(t.getObject()));
            if (graph.find(t.getSubject(), TYPE, Node.ANY).toList().size() > 1) {
                throw new VersionException(Code.INVALID, "The profile " + t.getSubject() + " can have only one type. Delete its old type in the same change.");
            }
        });
        return of(graph);
    }

    public Graph graph() {
        var graph = GraphFactory.createDefaultGraph();
        profiles.forEach((profile, type) -> graph.add(NodeFactory.createURI(Schemas.START + profile), TYPE, NodeFactory.createLiteralString(type.toString())));
        return graph;
    }

    /** The type of a profile, or null if the dataset does not have its schema. */
    public ProfileType of(String profile) {
        return profiles.get(profile);
    }

    /** The type of some data. The names of the graphs do not contain the end of a profile that is only for boundaries, for example EQBD. */
    // [impl->dsn~master-data-rule~2]
    public ProfileType of(Part.Kind kind, String profile) {
        var type = kind == Part.Kind.BOUNDARY ? profiles.get(Part.onlyForBoundaries(profile)) : null;
        return type != null ? type : profiles.get(profile);
    }
}
