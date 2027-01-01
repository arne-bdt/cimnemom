package io.github.arnebdt.cimnemom.supply;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.arnebdt.cimnemom.core.api.Change;
import io.github.arnebdt.cimnemom.core.api.Grid;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.DatasetGraphFactory;
import org.apache.jena.sparql.graph.GraphFactory;
import org.junit.jupiter.api.Test;

/** One transformer connects three substations. Each one has a load. */
class IslandsTest {

    private record Small(DatasetGraph data) implements Grid {

        @Override
        public Grid at(Instant time) {
            return this;
        }

        @Override
        public Optional<Change> lastChange(Node object, Node property) {
            return Optional.empty();
        }
    }

    private static Grid grid(String more) {
        var text = new StringBuilder("PREFIX : <urn:> PREFIX cim: <http://iec.ch/TC57/CIM100#>\n");
        for (var side : List.of("a", "b", "c")) {
            text.append("""
                    :%1$s cim:IdentifiedObject.name "%1$s" . :level%1$s a cim:VoltageLevel ; cim:VoltageLevel.Substation :%1$s .
                    :load%1$s cim:Equipment.EquipmentContainer :level%1$s .
                    :end%1$s a cim:Terminal ; cim:Terminal.ConductingEquipment :load%1$s ; cim:Terminal.ConnectivityNode :node%1$s .
                    :winding%1$s a cim:Terminal ; cim:Terminal.ConductingEquipment :transformer ; cim:Terminal.ConnectivityNode :node%1$s .
                    """.formatted(side));
        }
        var graph = GraphFactory.createDefaultGraph();
        RDFParser.fromString(text + more, Lang.TURTLE).parse(graph);
        var data = DatasetGraphFactory.create();
        data.addGraph(NodeFactory.createURI("urn:uuid:1"), graph);
        return new Small(data);
    }

    private static int pieces(String more) {
        return new Islands(new Topology(new Cim(grid(more)))).bySubstation().values().stream().collect(Collectors.toSet()).size();
    }

    @Test
    void onlyTheDisconnectedTerminalLosesItsConnection() {
        assertThat(pieces("")).isEqualTo(1);
        assertThat(pieces(":windingc cim:ACDCTerminal.connected false .")).isEqualTo(2);
        assertThat(pieces(":transformer cim:Equipment.inService false .")).isEqualTo(3);
    }

    /** XML permits "0" in place of "false". */
    @Test
    void theOtherFormOfAValueHasTheSameEffect() {
        assertThat(pieces(":transformer cim:Equipment.inService \"0\"^^<http://www.w3.org/2001/XMLSchema#boolean> .")).isEqualTo(3);
    }

    @Test
    void aFindingNamesBothPieces() {
        var finding = new ConnectionCheck().examine(grid(""), grid(":windingc cim:ACDCTerminal.connected false .")).getFirst();
        assertThat(finding.values()).isEqualTo(Map.of("substations", "c", "rest", "a, b"));
        assertThat(finding.code()).isEqualTo("lost");
    }
}
