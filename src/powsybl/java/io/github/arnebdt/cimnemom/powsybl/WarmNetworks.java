package io.github.arnebdt.cimnemom.powsybl;

import com.powsybl.commons.report.ReportNode;
import com.powsybl.iidm.network.extensions.LoadDetail;
import com.powsybl.loadflow.LoadFlowResult;
import io.github.arnebdt.cimnemom.powsybl.NmmNetworks.LoadedNetwork;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/** Keeps the networks of the last calculations in memory. A new calculation then reads only the differences. */
// [impl->dsn~powsybl-networks~2]
final class WarmNetworks {

    /** A network that only one calculation uses at the same time. */
    static final class Entry {
        private final String dataset;
        private final boolean hasLoadDetails;
        private LoadedNetwork loaded;
        private Instant used = Instant.now();
        /** The last successful calculation with this network, or null. */
        private LoadFlowResult result;

        private Entry(String dataset, LoadedNetwork loaded, boolean hasLoadDetails) {
            this.dataset = dataset;
            this.loaded = loaded;
            this.hasLoadDetails = hasLoadDetails;
        }

        LoadedNetwork loaded() {
            return loaded;
        }

        LoadFlowResult result() {
            return result;
        }

        void setResult(LoadFlowResult result) {
            this.result = result;
        }

        private boolean fits(String dataset, NmmClient.Selection selection, boolean needsLoadDetails) {
            var own = loaded.selection();
            return this.dataset.equals(dataset) && own.authorities().equals(selection.authorities()) && own.isIncomplete() == selection.isIncomplete() && hasLoadDetails == needsLoadDetails;
        }
    }

    private final int limit;
    /** The networks that no calculation uses now. */
    private final List<Entry> idle = new ArrayList<>();
    private int busy;

    WarmNetworks(int limit) {
        this.limit = limit;
    }

    /**
     * Get a network with the newest data of the selection. The caller must then call {@link #giveBack}, or {@link #discard} after an error:
     * the network can then contain old and new values, and nobody can use it again.
     */
    Entry take(NmmNetworks networks, String dataset, NmmClient.Selection selection, boolean needsLoadDetails) {
        var entry = find(dataset, selection, needsLoadDetails);
        try {
            if (entry != null) {
                entry.loaded = networks.updateIfPossible(entry.loaded, selection, ReportNode.NO_OP).orElse(null);
            }
            if (entry == null || entry.loaded == null) {
                // The memory of the old network is free before the service loads the new one.
                entry = new Entry(dataset, networks.load(selection), needsLoadDetails);
            }
            if (!needsLoadDetails) {
                // With this extension, OpenLoadFlow makes a new model of the grid after each change of a load.
                entry.loaded.network().getLoads().forEach(load -> load.removeExtension(LoadDetail.class));
            }
            return entry;
        } catch (RuntimeException | Error e) {
            discard();
            throw e;
        }
    }

    private synchronized Entry find(String dataset, NmmClient.Selection selection, boolean needsLoadDetails) {
        // A network of the same time has better start values.
        var found = idle.stream().filter(entry -> entry.fits(dataset, selection, needsLoadDetails))
                .max(Comparator.<Entry, Boolean>comparing(entry -> Objects.equals(entry.loaded.selection().scenarioTime(), selection.scenarioTime()))
                        .thenComparing(entry -> entry.used)).orElse(null);
        idle.remove(found);
        busy++;
        makeSpace();
        return found;
    }

    /** Networks in use also need memory. */
    private void makeSpace() {
        while (!idle.isEmpty() && idle.size() + busy > limit) {
            idle.stream().min(Comparator.comparing(entry -> entry.used)).ifPresent(idle::remove);
        }
    }

    synchronized void giveBack(Entry entry) {
        entry.used = Instant.now();
        busy--;
        idle.add(entry);
        makeSpace();
    }

    synchronized void discard() {
        busy--;
    }
}
