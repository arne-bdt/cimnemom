package io.github.arnebdt.cimnemom.nmm.model;

import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.sparql.graph.GraphFactory;

/** The origin of a scenario. */
public record Scenario(String name, String source, UUID sourceCommit, Instant start, Instant end, List<String> mas) {
    public static final Node GRAPH = NodeFactory.createURI("cgmes:scenario");
    private static final Node CREATOR = WorkingData.property("creator");
    private static final Node SOURCE = WorkingData.property("source");
    private static final Node SOURCE_COMMIT = WorkingData.property("sourceCommit");
    private static final Node START = WorkingData.property("start");
    private static final Node END = WorkingData.property("end");
    private static final Node AUTHORITY = WorkingData.property("authority");

    /** @param creator the name of the user who makes the scenario */
    public Graph graph(String creator) {
        var graph = GraphFactory.createDefaultGraph();
        graph.add(GRAPH, SOURCE, NodeFactory.createLiteralString(source));
        graph.add(GRAPH, SOURCE_COMMIT, WorkingData.commit(sourceCommit));
        graph.add(GRAPH, START, NodeFactory.createLiteralDT(start.toString(), XSDDatatype.XSDdateTime));
        graph.add(GRAPH, END, NodeFactory.createLiteralDT(end.toString(), XSDDatatype.XSDdateTime));
        graph.add(GRAPH, CREATOR, NodeFactory.createLiteralString(creator));
        mas.forEach(authority -> graph.add(GRAPH, AUTHORITY, NodeFactory.createLiteralString(authority)));
        return graph;
    }

    public static Scenario of(String name, Graph graph) {
        if (List.of(SOURCE, SOURCE_COMMIT, START, END).stream().anyMatch(property -> WorkingData.value(graph, GRAPH, property) == null)) {
            throw new VersionException(Code.NOT_FOUND, "The dataset " + name + " is not a scenario.");
        }
        return new Scenario(name, WorkingData.value(graph, GRAPH, SOURCE),
                Selector.parseId(WorkingData.value(graph, GRAPH, SOURCE_COMMIT).replaceFirst("^urn:uuid:", "")),
                Part.parseTime(WorkingData.value(graph, GRAPH, START)), Part.parseTime(WorkingData.value(graph, GRAPH, END)),
                WorkingData.values(graph, GRAPH, AUTHORITY));
    }

    /** The dataset that a scenario comes from, or null if the graph describes no scenario. */
    public static String source(Graph graph) {
        return graph.isEmpty() ? null : WorkingData.value(graph, GRAPH, SOURCE);
    }

    /** Tell if a user made this dataset as a scenario. */
    public static boolean isCreator(Graph graph, String user) {
        return !graph.isEmpty() && user.equals(WorkingData.value(graph, GRAPH, CREATOR));
    }
}
