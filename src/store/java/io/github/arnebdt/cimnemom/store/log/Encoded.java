package io.github.arnebdt.cimnemom.store.log;

import io.github.arnebdt.cimnemom.data.Blobs;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.GraphChange;
import io.github.arnebdt.cimnemom.version.GraphTasks;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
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

    /** Bytes that came from a client contain the same triples. Thus only a test of the values is necessary. */
    private static byte[] write(Set<Triple> triples, Optional<byte[]> known) {
        if (known.isEmpty()) {
            return Blobs.writeChecked(triples);
        }
        Blobs.requireCorrect(triples.stream());
        return known.get();
    }

    /** Write all changes. An incorrect value causes an exception. */
    public static Map<Node, Encoded> of(Changes changes) {
        return of(changes, Set.of());
    }

    /** @param omitted the graphs whose changes the caller stores itself */
    public static Map<Node, Encoded> of(Changes changes, Set<Node> omitted) {
        var names = changes.graphs().keySet().stream().filter(name -> !omitted.contains(name)).toList();
        var additions = new ConcurrentHashMap<Node, byte[]>();
        var deletions = new ConcurrentHashMap<Node, byte[]>();
        var tasks = new ArrayList<Runnable>();
        for (var name : names) {
            var change = changes.graphs().get(name);
            var known = changes.blobs(name);
            if (!change.additions().isEmpty()) {
                tasks.add(() -> additions.put(name, write(change.additions(), known.map(Changes.Blobs::additions))));
            }
            if (!change.deletions().isEmpty()) {
                tasks.add(() -> deletions.put(name, write(change.deletions(), known.map(Changes.Blobs::deletions))));
            }
        }
        if (changes.isLarge()) {
            GraphTasks.forEach(tasks, Runnable::run);
        } else {
            tasks.forEach(Runnable::run);
        }
        return names.stream().collect(Collectors.toMap(name -> name, name -> new Encoded(additions.get(name), deletions.get(name))));
    }
}
