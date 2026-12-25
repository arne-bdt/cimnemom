package io.github.arnebdt.cimnemom.store.log;

import io.github.arnebdt.cimnemom.data.Blobs;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.GraphChange;
import io.github.arnebdt.cimnemom.version.GraphTasks;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import org.apache.jena.graph.Node;

/** The changes of one graph in the format of the database. */
public record Encoded(byte[] additions, byte[] deletions) {

    GraphChange read() {
        return new GraphChange(Blobs.readTriples(additions), Blobs.readTriples(deletions));
    }

    /** Write all changes. An incorrect value causes an exception. */
    public static Map<Node, Encoded> of(Changes changes) {
        var result = new ConcurrentHashMap<Node, Encoded>();
        Consumer<Node> work = name -> {
            var change = changes.graphs().get(name);
            result.put(name, new Encoded(Blobs.writeChecked(change.additions()), Blobs.writeChecked(change.deletions())));
        };
        if (changes.isLarge()) {
            GraphTasks.forEach(changes.graphs().keySet(), work);
        } else {
            changes.graphs().keySet().forEach(work);
        }
        return result;
    }
}
