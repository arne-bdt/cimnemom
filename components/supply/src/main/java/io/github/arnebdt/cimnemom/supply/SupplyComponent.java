package io.github.arnebdt.cimnemom.supply;

import io.github.arnebdt.cimnemom.core.api.Component;
import io.github.arnebdt.cimnemom.core.api.GridRef;
import io.github.arnebdt.cimnemom.core.api.Host;
import java.time.Instant;
import java.util.List;

/** Registers the check, and the address that its part of the pages uses. */
public final class SupplyComponent implements Component {

    record Question(GridRef grid, Instant at) {
    }

    /** @param separated the identifiers of the substations without a connection to the grid */
    record Answer(List<String> separated) {
    }

    @Override
    public String name() {
        return "supply";
    }

    @Override
    public void start(Host host) {
        host.check("connection", new ConnectionCheck());
        host.route("state", Question.class, (question, grids) -> new Answer(new Islands(new Cim(grids.open(question.grid()).at(question.at()))).separated()));
    }
}
