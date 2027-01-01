package io.github.arnebdt.cimnemom.core.exchange;

import de.soptim.opencgmes.cimxml.graph.CimGraph;
import de.soptim.opencgmes.cimxml.graph.CimHeaderForm;
import de.soptim.opencgmes.cimxml.graph.CimProfile;
import io.github.arnebdt.cimnemom.core.grid.Problem;
import io.github.arnebdt.cimnemom.core.grid.Schema;
import java.io.InputStream;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Triple;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.riot.RiotException;
import org.apache.jena.riot.system.ErrorHandlerFactory;
import org.apache.jena.sparql.graph.GraphFactory;

/** Reads the two kinds of files: CIMXML with data, and the RDFS file of a profile. */
final class CimXml {

    /** @param unknown the properties that no schema describes */
    record Model(Header header, Map<String, Graph> graphs, Set<String> unknown) {
    }

    private CimXml() {
    }

    /** Test if the first element in the file is the header of a model. All other files can only be schemas. */
    static boolean isModel(InputStream in) {
        var factory = XMLInputFactory.newDefaultFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        try {
            var xml = factory.createXMLStreamReader(in);
            for (int elements = 0; xml.hasNext();) {
                if (xml.next() == XMLStreamConstants.START_ELEMENT && ++elements == 2) {
                    var type = xml.getNamespaceURI() + xml.getLocalName();
                    return Stream.of(CimHeaderForm.values()).flatMap(form -> Stream.of(form.fullType(), form.differenceType())).anyMatch(header -> header.getURI().equals(type));
                }
            }
            return false;
        } catch (XMLStreamException e) {
            throw new Problem("not-xml", Map.of("reason", String.valueOf(e.getMessage())));
        }
    }

    static Graph readSchema(InputStream in) {
        var graph = GraphFactory.createDefaultGraph();
        try {
            RDFParser.source(in).lang(Lang.RDFXML).base("urn:uuid:").errorHandler(ErrorHandlerFactory.errorHandlerSimple()).parse(graph);
        } catch (RiotException e) {
            throw new Problem("not-xml", Map.of("reason", String.valueOf(e.getMessage())));
        }
        return graph;
    }

    /** The keyword and the versions of the profile are in its RDFS file. */
    static CimProfile profile(Graph schema) {
        var cim = CimGraph.findCimNs(schema);
        if (cim != null) {
            // OpenCGMES needs the prefix, and the store does not keep it.
            var graph = GraphFactory.createDefaultGraph();
            schema.stream().forEach(graph::add);
            graph.getPrefixMapping().setNsPrefix("cim", cim);
            try {
                var profile = CimProfile.wrap(graph);
                if (profile.isHeaderProfile() || profile.getOwlVersionIris() != null && !profile.getOwlVersionIris().isEmpty()) {
                    return profile;
                }
            } catch (IllegalArgumentException e) {
                // The next line gives the same answer for all files that are not a schema.
            }
        }
        throw new Problem("not-a-schema", Map.of());
    }

    /** @param schemas finds the schemas of the profiles in the header, in the sequence of the administrator */
    static Model readModel(InputStream in, Function<Header, Map<String, Schema>> schemas) {
        try {
            var target = CimXmlReader.read(in, null, model -> {
                var header = Header.of(model);
                return new ModelTarget(header, new ProfileSplit(schemas.apply(header)));
            });
            return new Model(target.header(), target.split().graphs(), target.split().unknown());
        } catch (RiotException e) {
            throw new Problem("not-cimxml", Map.of("reason", String.valueOf(e.getMessage())));
        }
    }

    /** The content goes directly into the form of the store. */
    private record ModelTarget(Header header, ProfileSplit split) implements CimXmlReader.Target {

        @Override
        public void add(Triple triple) {
            split.add(triple);
        }

        @Override
        public void remove(Triple triple) {
            throw new IllegalStateException("The header of a difference model stops the import.");
        }
    }
}
