package io.github.arnebdt.cimnemom.store.log;

import io.github.arnebdt.cimnemom.data.Blobs;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.GraphChange;
import io.github.arnebdt.cimnemom.version.GraphTasks;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;

/**
 * The changes of one graph in the format of the database.
 *
 * @param additions the added triples, or null if there are none
 * @param deletions the deleted triples, or null if there are none
 */
public record Encoded(byte[] additions, byte[] deletions) {

    GraphChange read() {
        return new GraphChange(read(additions), read(deletions));
    }

    private static Set<Triple> read(byte[] blob) {
        return blob == null ? new HashSet<>() : Blobs.readTriples(blob);
    }

    private static byte[] write(Set<Triple> triples) {
        return triples.isEmpty() ? null : Blobs.writeChecked(triples);
    }

    /** Write all changes. An incorrect value causes an exception. */
    public static Map<Node, Encoded> of(Changes changes) {
        return of(changes, Set.of());
    }

    static Map<Node, Encoded> of(Changes changes, Set<Node> omitted) {
        var names = changes.graphs().keySet().stream().filter(name -> !omitted.contains(name)).toList();
        var result = new ConcurrentHashMap<Node, Encoded>();
        Consumer<Node> work = name -> {
            var change = changes.graphs().get(name);
            result.put(name, new Encoded(write(change.additions()), write(change.deletions())));
        };
        if (changes.isLarge()) {
            GraphTasks.forEach(names, work);
        } else {
            names.forEach(work);
        }
        return result;
    }
}
