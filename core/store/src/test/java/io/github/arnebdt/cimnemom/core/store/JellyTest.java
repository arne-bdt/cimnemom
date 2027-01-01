package io.github.arnebdt.cimnemom.core.store;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.apache.jena.datatypes.TypeMapper;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.junit.jupiter.api.Test;

class JellyTest {

    /** A difference names the blank nodes of its base. Thus their labels must stay also. */
    @Test
    void keepsEachTerm() {
        var name = NodeFactory.createURI("urn:uuid:0a1b2c3d-4e5f-6071-8293-a4b5c6d7e8f9");
        var blank = NodeFactory.createBlankNode("b 1");
        var triples = new ArrayList<Triple>();
        for (var term : List.of(name, blank, NodeFactory.createURI("http://example.org/ä#x"), NodeFactory.createLiteralString(""), NodeFactory.createLiteralString("😀\n\0"),
                NodeFactory.createLiteralLang("Netz", "de-AT"), NodeFactory.createLiteralDT("1.50", TypeMapper.getInstance().getSafeTypeByName("urn:type")))) {
            triples.add(Triple.create(name, name, term));
            triples.add(Triple.create(blank, name, term));
        }
        var found = new ArrayList<Triple>();
        Jelly.read(Jelly.write(triples.iterator()), found::add);
        assertThat(found).isEqualTo(triples);
    }
}
