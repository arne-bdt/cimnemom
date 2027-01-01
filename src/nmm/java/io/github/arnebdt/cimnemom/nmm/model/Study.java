package io.github.arnebdt.cimnemom.nmm.model;

import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.sparql.graph.GraphFactory;

/**
 * The origin of a study.
 *
 * @param projects  the projects of a future grid that the study contains, in their sequence
 * @param operating the study that the operating data comes from, or null
 */
public record Study(String name, String source, UUID sourceCommit, Instant start, Instant end, List<String> mas, @JsonInclude(JsonInclude.Include.NON_EMPTY) List<UUID> projects,
                    @JsonInclude(JsonInclude.Include.NON_NULL) Operating operating) {

    /** One version of a different study. */
    public record Operating(String study, UUID commit) {
    }

    public static final Node GRAPH = NodeFactory.createURI("cgmes:study");
    private static final Node CREATOR = WorkingData.property("creator");
    private static final Node SOURCE = WorkingData.property("source");
    private static final Node SOURCE_COMMIT = WorkingData.property("sourceCommit");
    private static final Node START = WorkingData.property("start");
    private static final Node END = WorkingData.property("end");
    private static final Node AUTHORITY = WorkingData.property("authority");
    private static final Node PROJECTS = WorkingData.property("projects");
    private static final Node OPERATING_SOURCE = WorkingData.property("operatingSource");
    private static final Node OPERATING_COMMIT = WorkingData.property("operatingSourceCommit");

    /** @param creator the name of the user who makes the study */
    public Graph graph(String creator) {
        var graph = GraphFactory.createDefaultGraph();
        graph.add(GRAPH, SOURCE, NodeFactory.createLiteralString(source));
        graph.add(GRAPH, SOURCE_COMMIT, WorkingData.commit(sourceCommit));
        graph.add(GRAPH, START, NodeFactory.createLiteralDT(start.toString(), XSDDatatype.XSDdateTime));
        graph.add(GRAPH, END, NodeFactory.createLiteralDT(end.toString(), XSDDatatype.XSDdateTime));
        graph.add(GRAPH, CREATOR, NodeFactory.createLiteralString(creator));
        mas.forEach(authority -> graph.add(GRAPH, AUTHORITY, NodeFactory.createLiteralString(authority)));
        if (!projects.isEmpty()) {
            graph.add(GRAPH, PROJECTS, NodeFactory.createLiteralString(projects.stream().map(UUID::toString).collect(Collectors.joining(" "))));
        }
        if (operating != null) {
            graph.add(GRAPH, OPERATING_SOURCE, NodeFactory.createLiteralString(operating.study()));
            graph.add(GRAPH, OPERATING_COMMIT, WorkingData.commit(operating.commit()));
        }
        return graph;
    }

    private static UUID commit(Graph graph, Node property) {
        return Selector.parseId(WorkingData.value(graph, GRAPH, property).replaceFirst("^urn:uuid:", ""));
    }

    public static Study of(String name, Graph graph) {
        if (List.of(SOURCE, SOURCE_COMMIT, START, END).stream().anyMatch(property -> WorkingData.value(graph, GRAPH, property) == null)) {
            throw new VersionException(Code.NOT_FOUND, "The dataset " + name + " does not contain the period of a study.");
        }
        var projects = WorkingData.value(graph, GRAPH, PROJECTS);
        var operating = WorkingData.value(graph, GRAPH, OPERATING_SOURCE);
        return new Study(name, WorkingData.value(graph, GRAPH, SOURCE), commit(graph, SOURCE_COMMIT),
                Part.parseTime(WorkingData.value(graph, GRAPH, START)), Part.parseTime(WorkingData.value(graph, GRAPH, END)),
                WorkingData.values(graph, GRAPH, AUTHORITY), projects == null ? List.of() : Stream.of(projects.split(" ")).map(UUID::fromString).toList(),
                operating == null ? null : new Operating(operating, commit(graph, OPERATING_COMMIT)));
    }

    /** The dataset that a study comes from, or null if the graph describes no study. */
    public static String source(Graph graph) {
        return graph.isEmpty() ? null : WorkingData.value(graph, GRAPH, SOURCE);
    }

    /** Tell if a user made this dataset as a study. */
    public static boolean isCreator(Graph graph, String user) {
        return !graph.isEmpty() && user.equals(WorkingData.value(graph, GRAPH, CREATOR));
    }
}
