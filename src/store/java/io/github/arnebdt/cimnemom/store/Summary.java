package io.github.arnebdt.cimnemom.store;

import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.Commit.ObjectCount;
import io.github.arnebdt.cimnemom.version.DatasetState;
import io.github.arnebdt.cimnemom.version.GraphChange;
import io.github.arnebdt.cimnemom.version.GraphTasks;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.sparql.core.Quad;
import org.apache.jena.vocabulary.RDF;

/** Counts the objects that a commit makes, changes and deletes. */
// [impl->dsn~commit-summary~1]
final class Summary {

    static final int MAX_ENTRIES = 100;
    static final int MAX_GRAPHS = 200;
    private static final Node TYPE = RDF.type.asNode();

    private static final class Counts {
        private long added;
        private long changed;
        private long deleted;

        private ObjectCount entry(String graph, String type) {
            return new ObjectCount(graph, type, added, changed, deleted);
        }
    }

    private Summary() {
    }

    /**
     * Count the objects.
     *
     * @param changes the changes that have an effect
     * @param after   the state after the changes
     * @return the numbers for each graph and class, or for each graph if there are many classes, or null if there are many graphs
     */
    static List<ObjectCount> of(Changes changes, DatasetState after) {
        if (changes.graphs().size() > MAX_GRAPHS) {
            return null;
        }
        // An import can contain many large graphs, and all edits of the dataset wait for this result.
        var counted = new ConcurrentHashMap<Node, Map<String, Counts>>();
        GraphTasks.forEach(changes.graphs().entrySet(), entry -> counted.put(entry.getKey(), count(entry.getValue(), after.graph(entry.getKey()))));
        var types = new ArrayList<ObjectCount>();
        var graphs = new ArrayList<ObjectCount>();
        changes.graphs().keySet().forEach(name -> {
            var graph = Quad.isDefaultGraph(name) ? Commit.DEFAULT_GRAPH : name.toString();
            var all = new Counts();
            counted.get(name).forEach((type, counts) -> {
                types.add(counts.entry(graph, type.isEmpty() ? null : type));
                all.added += counts.added;
                all.changed += counts.changed;
                all.deleted += counts.deleted;
            });
            graphs.add(all.entry(graph, null));
        });
        return List.copyOf(types.size() > MAX_ENTRIES ? graphs : types);
    }

    /** The numbers for each class, in the sequence of the names. The objects without a class have an empty text. */
    private static Map<String, Counts> count(GraphChange change, Graph after) {
        var subjects = new HashSet<Node>();
        var made = types(change.additions(), subjects);
        var gone = types(change.deletions(), subjects);
        // A text for each object would need much time after a large import.
        var result = new HashMap<Node, Counts>();
        for (var subject : subjects) {
            var newType = made.get(subject);
            var oldType = gone.get(subject);
            if (newType != null && oldType == null) {
                counts(result, newType).added++;
            } else if (newType == null && oldType != null) {
                counts(result, oldType).deleted++;
            } else {
                counts(result, type(after, subject)).changed++;
            }
        }
        var sorted = new TreeMap<String, Counts>();
        result.forEach((type, counts) -> sorted.put(type.equals(Node.ANY) ? "" : type.toString(), counts));
        return sorted;
    }

    private static Counts counts(Map<Node, Counts> result, Node type) {
        return result.computeIfAbsent(type, name -> new Counts());
    }

    /** The class of an object, or ANY if it has none. */
    private static Node type(Graph graph, Node subject) {
        var type = Node.ANY;
        var found = graph.find(subject, TYPE, Node.ANY);
        while (found.hasNext()) {
            var next = found.next().getObject();
            type = type.equals(Node.ANY) ? next : first(type, next);
        }
        return type;
    }

    private static Node first(Node one, Node other) {
        return one.toString().compareTo(other.toString()) <= 0 ? one : other;
    }

    /** Find the class of each object, and collect all subjects. */
    private static Map<Node, Node> types(Set<Triple> triples, Set<Node> subjects) {
        var types = new HashMap<Node, Node>();
        for (var triple : triples) {
            subjects.add(triple.getSubject());
            if (triple.getPredicate().equals(TYPE)) {
                types.merge(triple.getSubject(), triple.getObject(), Summary::first);
            }
        }
        return types;
    }
}
