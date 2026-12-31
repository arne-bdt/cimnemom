package io.github.arnebdt.cimnemom.nmm.model;

import io.github.arnebdt.cimnemom.version.Changes;
import java.util.Map;
import java.util.TreeMap;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.sparql.graph.GraphFactory;

/**
 * The types of the profiles that an administrator confirmed. They are in a graph of the dataset, thus each version has its own.
 *
 * @param profiles the types, by the short names of the profiles
 */
// [impl->dsn~profile-types~2]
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
     * Read the graph with the types. An unknown text is not a confirmed type. An error here would make the complete branch unusable, and nobody
     * could replace the text.
     */
    public static ProfileTypes of(Graph graph) {
        var profiles = new TreeMap<String, ProfileType>();
        graph.find(Node.ANY, TYPE, Node.ANY).forEach(t -> ProfileType.find(WorkingData.text(t.getObject()))
                .ifPresent(type -> profiles.put(t.getSubject().toString().replaceFirst("^" + Schemas.START, ""), type)));
        return new ProfileTypes(profiles);
    }

    /** Give an error if a change writes an unknown text, for example with SPARQL Update. */
    public static void requireKnown(Changes changes) {
        var change = changes.graphs().get(GRAPH);
        if (change != null) {
            change.additions().stream().filter(t -> t.getPredicate().equals(TYPE)).forEach(t -> ProfileType.of(WorkingData.text(t.getObject())));
        }
    }

    public Graph graph() {
        var graph = GraphFactory.createDefaultGraph();
        profiles.forEach((profile, type) -> graph.add(NodeFactory.createURI(Schemas.START + profile), TYPE, NodeFactory.createLiteralString(type.toString())));
        return graph;
    }

    /** The type of a profile, or null if nobody confirmed it. */
    public ProfileType of(String profile) {
        return profiles.get(profile);
    }
}
