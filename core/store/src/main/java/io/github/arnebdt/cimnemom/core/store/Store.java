package io.github.arnebdt.cimnemom.core.store;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import javax.sql.DataSource;
import org.apache.jena.graph.Graph;

/**
 * Keeps versions that never change, and histories that name them. {@link Merge} calculates what a save needs.
 *
 * <p>A save has three steps: {@link #write} the new versions, which nobody sees, merge them with the {@link #newest} state, and {@link #save} the
 * result. If a different person was faster, only the merge must start again. Many threads can use the store, but only one process.
 */
public final class Store implements AutoCloseable {

    /** Rows of other tables that belong to the same transaction. */
    @FunctionalInterface
    public interface Addition {

        Addition NONE = connection -> {
        };

        void write(Connection connection) throws SQLException;
    }

    private final Database database;
    private final Versions versions;
    private final Histories histories;
    private final ForkJoinPool threads;

    /**
     * Start the store, and make its tables if they do not exist.
     *
     * @param source  it must supply one connection for each thread that uses the store, and one that the store keeps
     * @param folder  the store can make its files again. Each server needs an own folder
     * @param threads encode and compare large graphs. The caller closes them
     * @throws IllegalStateException if a different process uses the database or the folder
     */
    public Store(DataSource source, Path folder, ForkJoinPool threads) {
        this.threads = threads;
        database = new Database(source);
        try {
            database.transaction(connection -> {
                try (var script = Store.class.getResourceAsStream("/db/store.sql"); var statement = connection.createStatement()) {
                    return statement.execute(new String(script.readAllBytes(), StandardCharsets.UTF_8));
                } catch (IOException e) {
                    throw new StoreException("The program is not complete.", e);
                }
            });
            versions = new Versions(database, folder);
        } catch (RuntimeException e) {
            database.close();
            throw e;
        }
        histories = new Histories(database);
    }

    /**
     * Write the content of a version. Nobody sees it until a save names it. Write many versions at the same time from many threads, but write the
     * similar version first. If the version exists, nothing occurs.
     *
     * @return the same graph from the files. Continue with it, because it needs almost no memory, and a {@link Difference} from it is fast to write
     */
    public Graph write(NewVersion version) {
        threads.invoke(ForkJoinTask.adapt(() -> versions.write(version)));
        return versions.graph(version.id());
    }

    /** Open the content of a version. This is fast, because the operating system reads only the used parts of the file. */
    public Graph graph(UUID version) {
        return versions.graph(version);
    }

    /** The versions that a calculation used for this version. They possibly do not exist now. */
    public Set<UUID> inputs(UUID version) {
        return versions.inputs(version);
    }

    /** The versions that no entry names, for example after a crash. */
    public Set<UUID> unnamed() {
        return versions.unnamed();
    }

    /** Delete versions that nobody will save. A version stays if an entry names it, or if an other version needs it. */
    public void delete(Collection<UUID> unnecessary) {
        versions.delete(unnecessary);
    }

    /** The last saved state of a history. If the history does not exist, the state has the number 0 and no entries. */
    public State newest(UUID history) {
        return histories.newest(history);
    }

    /** The state after the change with this number. */
    public State state(UUID history, int number) {
        return histories.state(history, number);
    }

    /** All changes of a history. The newest one is the first one. */
    public List<SavedChange> changes(UUID history) {
        return histories.changes(history);
    }

    public Optional<SavedChange> change(UUID id) {
        return histories.change(id);
    }

    /**
     * Save all or nothing. The first save makes the history.
     *
     * @param before   the state that the caller merged with
     * @param after    the complete new list
     * @param id       the identifier of the change. If a change with it exists, the result is this change, and nothing else occurs
     * @param addition more rows for the same transaction. It must be fast, because others wait for this history
     * @throws OutdatedException if "before" is not the newest state
     */
    public SavedChange save(State before, Entries after, UUID id, String who, String text, Addition addition) throws OutdatedException {
        database.requireOnlyProcess();
        return histories.save(before, after, id, who, text, addition);
    }

    @Override
    public void close() {
        versions.close();
        database.close();
    }
}
