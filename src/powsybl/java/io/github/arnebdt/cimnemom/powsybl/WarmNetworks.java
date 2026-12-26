package io.github.arnebdt.cimnemom.powsybl;

import com.powsybl.commons.report.ReportNode;
import com.powsybl.iidm.network.extensions.LoadDetail;
import com.powsybl.loadflow.LoadFlowResult;
import io.github.arnebdt.cimnemom.powsybl.NmmNetworks.LoadedNetwork;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Keeps the networks of the last calculations in memory. A new calculation then reads only the differences. */
// [impl->dsn~powsybl-networks~1]
final class WarmNetworks {

    /** A network that only one calculation uses at the same time. */
    static final class Entry {
        private final String dataset;
        private final boolean hasLoadDetails;
        private LoadedNetwork loaded;
        private Instant used = Instant.now();
        /** The last successful calculation with this network, and its parameters. */
        private LoadFlowResult result;
        private Map<String, String> parameters;

        private Entry(String dataset, LoadedNetwork loaded, boolean hasLoadDetails) {
            this.dataset = dataset;
            this.loaded = loaded;
            this.hasLoadDetails = hasLoadDetails;
        }

        LoadedNetwork loaded() {
            return loaded;
        }

        /** The last result if it had the same parameters, or null. */
        LoadFlowResult resultWith(Map<String, String> parameters) {
            return parameters.equals(this.parameters) ? result : null;
        }

        void setResult(LoadFlowResult result, Map<String, String> parameters) {
            this.result = result;
            this.parameters = parameters;
        }

        private boolean fits(String dataset, NmmClient.Selection selection, boolean needsLoadDetails) {
            var own = loaded.selection();
            return this.dataset.equals(dataset) && own.authorities().equals(selection.authorities()) && own.isIncomplete() == selection.isIncomplete() && hasLoadDetails == needsLoadDetails;
        }
    }

    private final int limit;
    /** The networks that no calculation uses now. */
    private final List<Entry> idle = new ArrayList<>();

    WarmNetworks(int limit) {
        this.limit = limit;
    }

    /** Get a network with the newest data of the selection. The caller must return it. After an error, the network can contain old and new values, and nobody can use it again. */
    Entry take(NmmNetworks networks, String dataset, NmmClient.Selection selection, boolean needsLoadDetails) {
        var entry = find(dataset, selection, needsLoadDetails);
        if (entry == null) {
            entry = new Entry(dataset, networks.load(selection), needsLoadDetails);
        } else {
            var next = networks.update(entry.loaded, selection, ReportNode.NO_OP);
            if (next.network() != entry.loaded.network()) {
                entry.setResult(null, null);
            }
            entry.loaded = next;
        }
        if (!needsLoadDetails) {
            // With this extension, OpenLoadFlow makes a new model of the grid after each change of a load.
            entry.loaded.network().getLoads().forEach(load -> load.removeExtension(LoadDetail.class));
        }
        return entry;
    }

    private synchronized Entry find(String dataset, NmmClient.Selection selection, boolean needsLoadDetails) {
        // A network of the same time has better start values.
        var found = idle.stream().filter(entry -> entry.fits(dataset, selection, needsLoadDetails))
                .max(Comparator.<Entry, Boolean>comparing(entry -> Objects.equals(entry.loaded.selection().scenarioTime(), selection.scenarioTime()))
                        .thenComparing(entry -> entry.used)).orElse(null);
        idle.remove(found);
        if (found == null && idle.size() >= limit) {
            // Make space before the new network, and not after it.
            idle.stream().min(Comparator.comparing(entry -> entry.used)).ifPresent(idle::remove);
        }
        return found;
    }

    synchronized void giveBack(Entry entry) {
        entry.used = Instant.now();
        idle.add(entry);
        while (idle.size() > limit) {
            idle.stream().min(Comparator.comparing(other -> other.used)).ifPresent(idle::remove);
        }
    }
}
