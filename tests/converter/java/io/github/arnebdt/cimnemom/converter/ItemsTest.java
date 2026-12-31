package io.github.arnebdt.cimnemom.converter;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.vocabulary.RDF;
import org.apache.jena.vocabulary.RDFS;
import org.junit.jupiter.api.Test;

/** Compares the table of the converter with the official vocabulary of CGMES 3.0, and the rules with their document. */
// [utest->dsn~conversion-items~1]
class ItemsTest {
    private static final Map<String, String> VOCABULARIES = Map.of("Equipment", "EQ", "EquipmentBoundary", "EQBD", "Operation", "OP", "ShortCircuit", "SC",
            "SteadyStateHypothesis", "SSH", "Topology", "TP", "StateVariables", "SV", "DiagramLayout", "DL", "GeographicalLocation", "GL");
    private static final Node USED = NodeFactory.createURI("http://iec.ch/TC57/1999/rdf-schema-extensions-19990926#AssociationUsed");

    private static Graph vocabulary(String name) {
        var graph = GraphMemFactory.createDefaultGraph();
        RDFParser.source(Path.of("tests/nmm/resources/schemas/cgmes-3.0/61970-600-2_" + name + "-AP-Voc-RDFS2020.rdf")).lang(Lang.RDFXML)
                .base("http://example.org/").parse(graph);
        return graph;
    }

    private static String name(Node node) {
        var iri = node.getURI();
        return iri.startsWith(CgmesVersion.V3_0.cim) ? "cim:" + iri.substring(CgmesVersion.V3_0.cim.length())
                : iri.startsWith(CgmesVersion.V3_0.european) ? "eu:" + iri.substring(CgmesVersion.V3_0.european.length()) : null;
    }

    @Test
    void theTableContainsAllPropertiesOfVersion3() {
        var wrong = new ArrayList<String>();
        VOCABULARIES.forEach((vocabulary, profile) -> {
            var graph = vocabulary(vocabulary);
            graph.stream(Node.ANY, RDF.type.asNode(), RDF.Property.asNode()).map(triple -> triple.getSubject()).forEach(property -> {
                var name = name(property);
                var domain = graph.stream(property, RDFS.domain.asNode(), Node.ANY).findFirst().orElseThrow().getObject();
                boolean unused = graph.contains(property, USED, NodeFactory.createLiteralString("No"));
                // The properties of a datatype are not in the files.
                if (name == null || unused || Items.type(name(domain)) == null) {
                    return;
                }
                var item = Items.property(name);
                if (item == null || !item.in30().contains(profile)) {
                    wrong.add(profile + " " + name);
                }
            });
        });
        assertThat(wrong).isEmpty();
    }

    @Test
    void theTableContainsNoOtherItemsOfVersion3() {
        var all = new TreeSet<String>();
        for (var vocabulary : VOCABULARIES.keySet()) {
            vocabulary(vocabulary).stream().map(triple -> triple.getSubject()).filter(Node::isURI).map(ItemsTest::name)
                    .filter(java.util.Objects::nonNull).forEach(all::add);
        }
        for (var item : Items.all()) {
            assertThat(all.contains(item.name())).as(item.name()).isEqualTo(!item.in30().isEmpty());
        }
        assertThat(Items.classes()).contains("cim:Breaker").hasSizeGreaterThan(150);
        assertThat(Items.properties()).hasSizeGreaterThan(500);
    }

    /** The European namespace has a different IRI in each version. */
    @Test
    void version2ContainsItsItems() throws Exception {
        var all = new TreeSet<String>();
        try (var files = Files.newDirectoryStream(Path.of("tests/nmm/resources/schemas/cgmes-2.4.15"), "*.rdf")) {
            for (var file : files) {
                var graph = GraphMemFactory.createDefaultGraph();
                RDFParser.source(file).lang(Lang.RDFXML).base("http://example.org/").parse(graph);
                graph.stream().map(triple -> triple.getSubject()).filter(Node::isURI).map(Node::getURI)
                        .map(iri -> iri.replace(CgmesVersion.V2_4_15.cim, "cim:").replace(CgmesVersion.V2_4_15.european, "eu:")).forEach(all::add);
            }
        }
        for (var item : Items.all()) {
            assertThat(all.contains(item.name())).as(item.name()).isEqualTo(!item.in24().isEmpty());
        }
    }

    /** docs/conversion-rules.md is the only place for the text of the rules. */
    @Test
    void theDocumentContainsEachRule() throws Exception {
        var text = Files.readString(Path.of("docs/conversion-rules.md"));
        var found = Pattern.compile("^\\| \\*\\*([A-Z]\\d+)\\*\\* \\|", Pattern.MULTILINE).matcher(text).results().map(match -> match.group(1)).toList();
        assertThat(found).containsExactlyInAnyOrderElementsOf(Arrays.stream(Rule.values()).map(Rule::name).toList());
        assertThat(text).contains("version " + Rule.VERSION + " of the rules").contains(Identifiers.NAMESPACE.toString());
    }

    /** The document names each kind of entry that the rules use. */
    @Test
    void theDocumentContainsEachKindOfEntry() throws Exception {
        var text = Files.readString(Path.of("docs/conversion-rules.md"));
        assertThat(List.of(EntryKind.values())).allSatisfy(kind -> assertThat(text).contains("| `" + kind + "`"));
        assertThat(Arrays.stream(EntryKind.values()).map(EntryKind::toString).collect(Collectors.toSet())).hasSize(EntryKind.values().length);
    }
}
