package io.github.arnebdt.cimnemom.supply;

import io.github.arnebdt.cimnemom.core.api.Component;
import io.github.arnebdt.cimnemom.core.api.Host;

/** Registers the check. */
public final class SupplyComponent implements Component {

    @Override
    public String name() {
        return "supply";
    }

    @Override
    public void start(Host host) {
        host.check("connection", new ConnectionCheck());
    }
}
