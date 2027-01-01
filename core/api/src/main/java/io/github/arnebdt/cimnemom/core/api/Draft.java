package io.github.arnebdt.cimnemom.core.api;

import java.util.Set;
import java.util.UUID;
import org.apache.jena.graph.Graph;

/** An unsaved change. Only its owner can see it. The end of the draft deletes it if nobody saved it. */
public interface Draft extends AutoCloseable {

    UUID id();

    Grid before();

    Grid after();

    void edit(Part part, Period period, Graph added, Graph removed);

    /** @param inputs the versions that a calculation used, or an empty set */
    void replace(Part part, Period period, Graph content, Set<UUID> inputs);

    void remove(Part part, Period period);

    /** Put the difference of two grids into this draft. For "undo", "from" is the state after a change, and "to" is the state before it. */
    void apply(Grid from, Grid to);

    Preview preview();

    /** @param mine true for the value of this draft, false for the saved value */
    void decide(Conflict conflict, boolean mine);

    /**
     * Save all of the draft or nothing.
     *
     * @param seen the preview that the person saw
     * @throws NotSaved if the present preview has more to tell than this one, or if something prevents the save
     */
    Change save(String text, Preview seen) throws NotSaved;

    @Override
    void close();
}
