package io.github.arnebdt.cimnemom.supply;

import io.github.arnebdt.cimnemom.core.api.Component;
import io.github.arnebdt.cimnemom.core.api.GridRef;
import io.github.arnebdt.cimnemom.core.api.Host;
import java.time.Instant;

/** Registers the check, and the address for the drawing in the pages. */
public final class SupplyComponent implements Component {

    record Question(GridRef grid, Instant at) {
    }

    @Override
    public String name() {
        return "supply";
    }

    @Override
    public void start(Host host) {
        host.check("connection", new ConnectionCheck());
        host.route("picture", Question.class, (question, grids) -> Picture.of(new Topology(new Cim(grids.open(question.grid()).at(question.at())))));
    }
}
