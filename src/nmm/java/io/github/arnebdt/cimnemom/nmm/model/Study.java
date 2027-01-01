package io.github.arnebdt.cimnemom.nmm.model;

import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.time.LocalDate;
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
 * @param timedData the study that the data with times comes from, or null
 * @param grid      the grid that the user selected, or null for the newest data of the source or for a commit
 */
// [impl->dsn~study-origin-grid~1]
public record Study(String name, String source, UUID sourceCommit, Instant start, Instant end, List<String> mas, @JsonInclude(JsonInclude.Include.NON_EMPTY) List<UUID> projects,
                    @JsonInclude(JsonInclude.Include.NON_NULL) TimedData timedData, @JsonInclude(JsonInclude.Include.NON_NULL) Grid grid) {

    /** One version of a different study. */
    public record TimedData(String study, UUID commit) {
    }

    /**
     * The selected grid in the words of the user. The titles stay, also if somebody deletes a project later.
     *
     * @param date    the date of a future grid, or null
     * @param branch  the branch of the source, or null for main
     * @param tag     the tag of the source, or null
     * @param project the title of the project with this branch, or null
     * @param leftOut the titles of the projects up to the date that the grid does not contain
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record Grid(LocalDate date, String branch, String tag, String project, List<String> leftOut) {
    }

    public static final Node GRAPH = NodeFactory.createURI("cgmes:study");
    private static final Node CREATOR = WorkingData.property("creator");
    private static final Node SOURCE = WorkingData.property("source");
    private static final Node SOURCE_COMMIT = WorkingData.property("sourceCommit");
    private static final Node START = WorkingData.property("start");
    private static final Node END = WorkingData.property("end");
    private static final Node AUTHORITY = WorkingData.property("authority");
    private static final Node PROJECTS = WorkingData.property("projects");
    private static final Node TIMED_DATA_SOURCE = WorkingData.property("timedDataSource");
    private static final Node TIMED_DATA_COMMIT = WorkingData.property("timedDataSourceCommit");
    private static final Node GRID_DATE = WorkingData.property("gridDate");
    private static final Node GRID_BRANCH = WorkingData.property("gridBranch");
    private static final Node GRID_TAG = WorkingData.property("gridTag");
    private static final Node GRID_PROJECT = WorkingData.property("gridProject");
    private static final Node LEFT_OUT = WorkingData.property("leftOutProject");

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
        if (timedData != null) {
            graph.add(GRAPH, TIMED_DATA_SOURCE, NodeFactory.createLiteralString(timedData.study()));
            graph.add(GRAPH, TIMED_DATA_COMMIT, WorkingData.commit(timedData.commit()));
        }
        if (grid != null) {
            add(graph, GRID_DATE, grid.date() == null ? null : grid.date().toString());
            add(graph, GRID_BRANCH, grid.branch());
            add(graph, GRID_TAG, grid.tag());
            add(graph, GRID_PROJECT, grid.project());
            grid.leftOut().forEach(title -> add(graph, LEFT_OUT, title));
        }
        return graph;
    }

    private static void add(Graph graph, Node property, String text) {
        if (text != null) {
            graph.add(GRAPH, property, NodeFactory.createLiteralString(text));
        }
    }

    private static Grid grid(Graph graph) {
        if (Stream.of(GRID_DATE, GRID_BRANCH, GRID_TAG).allMatch(property -> WorkingData.value(graph, GRAPH, property) == null)) {
            return null;
        }
        var date = WorkingData.value(graph, GRAPH, GRID_DATE);
        return new Grid(date == null ? null : LocalDate.parse(date), WorkingData.value(graph, GRAPH, GRID_BRANCH), WorkingData.value(graph, GRAPH, GRID_TAG),
                WorkingData.value(graph, GRAPH, GRID_PROJECT), WorkingData.values(graph, GRAPH, LEFT_OUT));
    }

    private static UUID commit(Graph graph, Node property) {
        return Selector.parseId(WorkingData.value(graph, GRAPH, property).replaceFirst("^urn:uuid:", ""));
    }

    public static Study of(String name, Graph graph) {
        if (List.of(SOURCE, SOURCE_COMMIT, START, END).stream().anyMatch(property -> WorkingData.value(graph, GRAPH, property) == null)) {
            throw new VersionException(Code.NOT_FOUND, "The dataset " + name + " does not contain the period of a study.");
        }
        var projects = WorkingData.value(graph, GRAPH, PROJECTS);
        var timedData = WorkingData.value(graph, GRAPH, TIMED_DATA_SOURCE);
        return new Study(name, WorkingData.value(graph, GRAPH, SOURCE), commit(graph, SOURCE_COMMIT),
                Part.parseTime(WorkingData.value(graph, GRAPH, START)), Part.parseTime(WorkingData.value(graph, GRAPH, END)),
                WorkingData.values(graph, GRAPH, AUTHORITY), projects == null ? List.of() : Stream.of(projects.split(" ")).map(UUID::fromString).toList(),
                timedData == null ? null : new TimedData(timedData, commit(graph, TIMED_DATA_COMMIT)), grid(graph));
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
