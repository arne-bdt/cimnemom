package io.github.arnebdt.cimnemom.store.log;

import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.GraphChange;
import io.github.arnebdt.cimnemom.version.GraphContent;
import io.github.arnebdt.cimnemom.version.GraphState;
import io.github.arnebdt.cimnemom.version.Operation;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.LongConsumer;
import java.util.function.LongSupplier;
import org.apache.jena.graph.Node;

/** The permanent storage of one dataset. The first event has the number 1. */
// [impl->dsn~event-log~2]
public interface EventLog {

    /** A different server wrote an event with this number. */
    final class OutdatedException extends RuntimeException {
        OutdatedException(Throwable cause) {
            super("A different server changed the dataset.", cause);
        }
    }

    /** The events with a larger number, in their sequence. */
    List<Event> read(long after);

    /**
     * An event and its data.
     *
     * @param changes the changes of a new commit relative to its first parent, or null
     * @param created the graphs that did not exist in the first parent. The changes contain all their triples also.
     * @param copies  graphs that the commit adds, and that the database contains already
     * @param replaced graphs whose new content the database contains already. The transaction also writes a snapshot of them, thus the content stays.
     */
    record Entry(Event event, Changes changes, Map<Node, GraphState> created, Map<Node, Stored> copies, Map<Node, GraphContent> replaced) {
    }

    /**
     * A complete graph in the database.
     *
     * @param log        the log of its dataset
     * @param isSnapshot if true, it is the snapshot at the commit. If not, it is the first version, and the commit added all its triples.
     */
    // [impl->dsn~graph-copies~2]
    record Stored(EventLog log, UUID commit, boolean isSnapshot) {
    }

    /** The database does not contain a graph for a copy now. For example, a cleanup deleted the snapshot a moment ago. */
    final class MissingCopyException extends RuntimeException {
        MissingCopyException() {
            super("A graph of the other dataset is not in the database.");
        }
    }

    /**
     * Store events. A new branch must be in memory, and a deleted branch not. When this method returns, the events are permanent. After an exception, nothing changed.
     *
     * @param number  gives the number of the first event. The log asks for it after the encoding of the data, directly before the transaction.
     *                An exception stops the action.
     * @param deleted the commits whose changes and snapshots the server deletes
     * @param operation the operation that gets the target of the last event as its commit, or null
     * @throws OutdatedException    if an event with this number exists
     * @throws MissingCopyException if a graph for a copy is not in the database
     * @throws VersionException     if the operation has a newer attempt or a commit
     */
    void append(LongSupplier number, List<Entry> entries, Collection<UUID> deleted, Operation operation);

    /**
     * Store the contents of an unsaved commit now. They belong to this server until {@link #append} stores the commit, or until somebody discards it.
     *
     * @param contents the complete new graphs and the changes of replaced graphs, each with its bytes from the client, or with null
     * @param claim    gets the number of the bytes of the contents directly before the transaction. An exception stops the action.
     * @return the number of these bytes. A content that a saved commit uses also does not count.
     * @throws VersionException if the temporary data of all servers needs more space than the limit
     */
    // [impl->dsn~unsaved-contents~2]
    long writeUnsaved(UUID commit, Map<GraphContent, byte[]> contents, LongConsumer claim);

    /** Tell if the database contains a content now. */
    // [impl->dsn~replaced-graphs~1]
    boolean isStored(GraphContent content);

    /** Tell if {@link #writeUnsaved} is possible. Without a database, all data is in memory. */
    boolean canWriteUnsaved();

    /** Nobody needs these unsaved commits now. Their contents disappear later, because a query can still read them. */
    // [impl->dsn~unsaved-contents~2]
    void discardUnsaved(Collection<UUID> commits);

    /** The database contains these commits, but the answer of {@link #append} got lost. Their contents are not unsaved now. */
    // [impl->dsn~unsaved-contents~2]
    void savedUnsaved(Collection<UUID> commits);

    /** The branches that must be in memory. */
    // [impl->dsn~loaded-branches~2]
    Set<String> loaded();

    /** Record the decision of a user to load or to unload branches. */
    void setLoaded(Collection<String> branches, boolean loaded, String author);

    /** The changes of one commit in all its graphs. */
    Changes changes(UUID commit);

    /** The changes of some graphs. For each graph, the changes have the same sequence as its commits. */
    Map<Node, List<GraphChange>> changes(Map<Node, List<UUID>> commits);

    /** The commits with a snapshot, and the graphs that these snapshots contain. */
    Map<UUID, Set<Node>> snapshots();

    /** Read complete graphs of this dataset. The result does not contain a graph that is not in the database. */
    Map<Node, GraphState> graphs(Map<Node, Stored> stored);

    /** Store a complete graph. A snapshot only saves time. */
    void writeSnapshot(UUID commit, Node name, GraphState state);
}
