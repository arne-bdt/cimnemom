package io.github.arnebdt.cimnemom.nmm.store;

import io.github.arnebdt.cimnemom.version.GraphTasks;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.sparql.core.Var;

/**
 * Reads some objects of one version. It does not read complete graphs, thus the time depends on the number of these objects.
 *
 * @param view the names of the graphs in the queries of {@link #construct(Collection, String)}, or null for the stored names
 */
public record ObjectReader(StoreClient store, String dataset, UUID commit, String view) {

    public ObjectReader(StoreClient store, String dataset, UUID commit) {
        this(store, dataset, commit, null);
    }

    private static final int OBJECTS_IN_QUERY = 1000;
    /** A query for more than one graph asks for this number of objects, together for all graphs. */
    private static final int OBJECTS_OF_GRAPHS = 10_000;
    private static final Var G = Var.alloc("g");
    private static final Var S = Var.alloc("s");
    private static final Var P = Var.alloc("p");
    private static final Var O = Var.alloc("o");

    /** The names of nodes for a query. */
    public static String values(Collection<Node> nodes) {
        return nodes.stream().map(node -> "<" + node.getURI() + ">").collect(Collectors.joining(" "));
    }

    /** Identifiers come from imported files. Only a correct IRI can be in a query. */
    public static boolean isSafe(Node node) {
        return node.isURI() && node.getURI().chars().noneMatch(c -> c <= ' ' || "<>\"{}|^`\\".indexOf(c) >= 0);
    }

    /** Divide many objects, so that one query of {@link #complete(Node, Collection)} reads each part. One part has all objects if this needs the complete graph. */
    public static List<List<Node>> batches(Collection<Node> objects) {
        return GraphTasks.parts(List.copyOf(objects), objects.stream().allMatch(ObjectReader::isSafe) ? OBJECTS_IN_QUERY : Math.max(1, objects.size()));
    }

    /** Execute a query for many objects in parts. The text %s stands for the objects. */
    public List<Triple> construct(Collection<Node> objects, String query) {
        var found = new ArrayList<Triple>();
        var list = objects.stream().filter(ObjectReader::isSafe).distinct().toList();
        for (int i = 0; i < list.size(); i += OBJECTS_IN_QUERY) {
            store.construct(dataset, commit, view, query.replace("%s", values(list.subList(i, Math.min(list.size(), i + OBJECTS_IN_QUERY))))).find().forEach(found::add);
        }
        return found;
    }

    /** The statements about some objects. A query cannot contain each identifier. In this case, the service reads the complete graph. */
    public List<Triple> objects(Node graph, Collection<Node> subjects) {
        if (subjects.stream().allMatch(ObjectReader::isSafe)) {
            return construct(subjects, "CONSTRUCT { ?s ?p ?o } { GRAPH <" + graph.getURI() + "> { VALUES ?s { %s } ?s ?p ?o } }");
        }
        var wanted = Set.copyOf(subjects);
        return store.graphOrEmpty(dataset, commit, graph).find().filterKeep(t -> wanted.contains(t.getSubject())).toList();
    }

    /** The number of graphs that one call of {@link #complete(Collection, Collection, int)} should read. */
    public static int graphsInQuery(int objects) {
        return Math.max(1, OBJECTS_OF_GRAPHS / Math.max(1, objects));
    }

    /**
     * The statements about some objects in each graph, also about their blank nodes. For many small graphs, this needs far fewer queries than one call for each graph.
     *
     * @param maximum the largest number of statements for one query. If there are more, the result is not complete.
     */
    public Map<Node, List<Triple>> complete(Collection<Node> graphs, Collection<Node> subjects, int maximum) {
        if (graphs.size() == 1 || !Stream.concat(graphs.stream(), subjects.stream()).allMatch(ObjectReader::isSafe)) {
            return graphs.stream().collect(Collectors.toMap(Function.identity(), graph -> complete(graph, subjects)));
        }
        var found = new HashMap<Node, List<Triple>>();
        graphs.forEach(graph -> found.put(graph, new ArrayList<>()));
        var list = List.copyOf(subjects);
        for (int i = 0; i < list.size(); i += OBJECTS_IN_QUERY) {
            store.select(dataset, commit, "SELECT ?g ?s ?p ?o { VALUES ?g { " + values(graphs) + " } VALUES ?s { " + values(list.subList(i, Math.min(list.size(), i + OBJECTS_IN_QUERY)))
                    + " } GRAPH ?g { ?s ?p ?o } } LIMIT " + maximum, row -> found.get(row.get(G)).add(Triple.create(row.get(S), row.get(P), row.get(O))));
        }
        // A table gives new names to blank nodes. Only a graph as the result keeps the names.
        found.replaceAll((graph, statements) -> statements.stream().anyMatch(t -> t.getObject().isBlank()) ? complete(graph, subjects) : statements);
        return found;
    }

    /** The statements about some objects and about the blank nodes that they contain. */
    public List<Triple> complete(Node graph, Collection<Node> subjects) {
        var found = new LinkedHashSet<>(objects(graph, subjects));
        var path = new StringBuilder("?s ?p0 ?b0 . FILTER(isBlank(?b0)) ");
        var users = found.stream().filter(t -> t.getObject().isBlank()).map(Triple::getSubject).distinct().toList();
        // A blank node has no name in a query. Thus each query contains the complete way from the object.
        for (int i = 0; !users.isEmpty(); i++) {
            var nested = construct(users, "CONSTRUCT { ?b" + i + " ?p ?o } { GRAPH <" + graph.getURI() + "> { VALUES ?s { %s } " + path + "?b" + i + " ?p ?o } }");
            if (!found.addAll(nested) || nested.stream().noneMatch(t -> t.getObject().isBlank())) {
                break;
            }
            path.append("?b").append(i).append(" ?p").append(i + 1).append(" ?b").append(i + 1).append(" . FILTER(isBlank(?b").append(i + 1).append(")) ");
        }
        return List.copyOf(found);
    }
}
