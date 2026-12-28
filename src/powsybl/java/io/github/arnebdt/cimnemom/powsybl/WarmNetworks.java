package io.github.arnebdt.cimnemom.powsybl;

import com.powsybl.commons.report.ReportNode;
import com.powsybl.loadflow.LoadFlowParameters;
import com.powsybl.loadflow.LoadFlowResult;
import com.powsybl.openloadflow.OpenLoadFlowParameters;
import io.github.arnebdt.cimnemom.powsybl.NmmNetworks.LoadedNetwork;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Keeps the networks of the last calculations in memory. A new calculation then reads only the differences. The last calculation has no effect on the next one. */
// [impl->dsn~powsybl-networks~3]
final class WarmNetworks {

    /** A network that only one calculation uses at the same time. */
    static final class Entry {
        private final String dataset;
        private LoadedNetwork loaded;
        private Instant used = Instant.now();
        /** The result that the network contains, or null. */
        private LoadFlowResult result;
        private LoadFlowParameters parameters;

        private Entry(String dataset, LoadedNetwork loaded) {
            this.dataset = dataset;
            this.loaded = loaded;
        }

        LoadedNetwork loaded() {
            return loaded;
        }

        /** @return the result that the network contains, or nothing if it belongs to different values or parameters */
        Optional<LoadFlowResult> result(LoadFlowParameters parameters) {
            return result != null && OpenLoadFlowParameters.equals(this.parameters, parameters) ? Optional.of(result) : Optional.empty();
        }

        /** @param result null if the network contains no result, or not only a result */
        void setResult(LoadFlowResult result, LoadFlowParameters parameters) {
            this.result = result;
            this.parameters = parameters;
        }

        private boolean fits(String dataset, NmmClient.Selection selection) {
            var own = loaded.selection();
            return this.dataset.equals(dataset) && own.authorities().equals(selection.authorities()) && own.isIncomplete() == selection.isIncomplete();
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
     *
     * @param isNew true if the calculation needs the voltages of the data. A network from the memory contains those of the last calculation. The new network replaces it.
     */
    Entry take(NmmNetworks networks, String dataset, NmmClient.Selection selection, boolean isNew) {
        var entry = find(dataset, selection);
        if (isNew) {
            entry = null;
        }
        try {
            if (entry != null) {
                var before = entry.loaded;
                entry.loaded = networks.updateIfPossible(before, selection, ReportNode.NO_OP).orElse(null);
                if (entry.loaded != null && !entry.loaded.hasSameValues(before)) {
                    entry.setResult(null, null);
                }
            }
            if (entry == null || entry.loaded == null) {
                // The memory of the old network is free before the service loads the new one.
                entry = new Entry(dataset, networks.load(selection));
            }
            return entry;
        } catch (RuntimeException | Error e) {
            discard();
            throw e;
        }
    }

    private synchronized Entry find(String dataset, NmmClient.Selection selection) {
        // A network of the same time has fewer differences.
        var found = idle.stream().filter(entry -> entry.fits(dataset, selection))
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
