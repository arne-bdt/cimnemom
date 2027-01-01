package io.github.arnebdt.cimnemom.core.exchange;

import static org.assertj.core.api.Assertions.assertThat;

import de.soptim.opencgmes.cimxml.graph.CimModelHeader;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.vocabulary.RDF;
import org.junit.jupiter.api.Test;

class CimXmlReaderTest {

    private static final String START = """
            <rdf:RDF xmlns:cim="http://iec.ch/TC57/CIM100#" xmlns:md="http://iec.ch/TC57/61970-552/ModelDescription/1#"
                xmlns:dm="http://iec.ch/TC57/61970-552/DifferenceModel/1#" xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
            """;
    private static final String LOAD = "a0a0a0a0-0000-4000-8000-000000000001";

    private record Content(CimModelHeader header, List<Triple> added, List<Triple> removed) implements CimXmlReader.Target {

        @Override
        public void add(Triple triple) {
            added.add(triple);
        }

        @Override
        public void remove(Triple triple) {
            removed.add(triple);
        }
    }

    private static Content read(String content) {
        return CimXmlReader.read(file(content), null, header -> new Content(header, new ArrayList<>(), new ArrayList<>()));
    }

    @Test
    void aFullModelHasOnlyAddedStatements() {
        var content = read("""
                <md:FullModel rdf:about="urn:uuid:a0a0a0a0-0000-4000-8000-000000000009"><md:Model.version>7</md:Model.version></md:FullModel>
                <cim:EnergyConsumer rdf:ID="_%s"><cim:Equipment.EquipmentContainer rdf:resource="#_line1"/></cim:EnergyConsumer>
                """.formatted(LOAD));
        assertThat(content.added).containsExactlyInAnyOrder(Triple.create(iri("urn:uuid:" + LOAD), RDF.type.asNode(), cim("EnergyConsumer")),
                Triple.create(iri("urn:uuid:" + LOAD), cim("Equipment.EquipmentContainer"), iri("urn:uuid:line1")));
        assertThat(content.removed).isEmpty();
        assertThat(content.header.contains(iri("urn:uuid:a0a0a0a0-0000-4000-8000-000000000009"), iri("http://iec.ch/TC57/61970-552/ModelDescription/1#Model.version"), Node.ANY)).isTrue();
    }

    @Test
    void aDifferenceModelHasThreeGroups() {
        var content = read("""
                <dm:DifferenceModel rdf:about="urn:uuid:a0a0a0a0-0000-4000-8000-000000000009">
                <dm:preconditions rdf:parseType="Statements">%1$s1%2$s</dm:preconditions>
                <dm:reverseDifferences rdf:parseType="Statements">%1$s2%2$s</dm:reverseDifferences>
                <dm:forwardDifferences rdf:parseType="Statements">%1$s3%2$s</dm:forwardDifferences>
                </dm:DifferenceModel>""".formatted("<rdf:Description rdf:about=\"#_" + LOAD + "\"><cim:EnergyConsumer.p>", "</cim:EnergyConsumer.p></rdf:Description>"));
        assertThat(content.removed).extracting(triple -> triple.getObject().getLiteralLexicalForm()).containsExactly("1", "2");
        assertThat(content.added).extracting(triple -> triple.getObject().getLiteralLexicalForm()).containsExactly("3");
    }

    @Test
    void aFileCanHaveNoHeader() {
        assertThat(read("<cim:Line rdf:ID=\"_" + LOAD + "\"/>").header).isNull();
    }

    private static ByteArrayInputStream file(String content) {
        return new ByteArrayInputStream((START + content + "</rdf:RDF>").getBytes(StandardCharsets.UTF_8));
    }

    private static Node cim(String name) {
        return iri("http://iec.ch/TC57/CIM100#" + name);
    }

    private static Node iri(String iri) {
        return NodeFactory.createURI(iri);
    }
}
