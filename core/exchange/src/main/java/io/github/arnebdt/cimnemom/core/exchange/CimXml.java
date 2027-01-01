package io.github.arnebdt.cimnemom.core.exchange;

import de.soptim.opencgmes.cimxml.CimXmlDocumentContext;
import de.soptim.opencgmes.cimxml.graph.CimGraph;
import de.soptim.opencgmes.cimxml.graph.CimHeaderForm;
import de.soptim.opencgmes.cimxml.graph.CimProfile;
import de.soptim.opencgmes.cimxml.parser.ReaderCIMXML_StAX_SR;
import de.soptim.opencgmes.cimxml.parser.system.StreamCimXmlToDatasetGraph;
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
import org.apache.jena.riot.system.ErrorHandler;
import org.apache.jena.riot.system.ErrorHandlerFactory;
import org.apache.jena.sparql.graph.GraphFactory;

/** Reads the two kinds of files: CIMXML with data, and the RDFS file of a profile. */
final class CimXml {

    /** @param unknown the properties that no schema describes */
    record Model(Header header, Map<String, Graph> graphs, Set<String> unknown) {
    }

    /** An error becomes an exception. A usual warning is that a file is not exactly as OpenCGMES expects it. */
    private static final ErrorHandler ONLY_ERRORS = ErrorHandlerFactory.errorHandlerSimple();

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
            RDFParser.source(in).lang(Lang.RDFXML).base("urn:uuid:").errorHandler(ONLY_ERRORS).parse(graph);
        } catch (RiotException e) {
            throw new Problem("not-xml", Map.of("reason", String.valueOf(e.getMessage())));
        }
        return graph;
    }

    /** The keyword and the versions of the profile are in its RDFS file. */
    static CimProfile profile(Graph schema) {
        try {
            var graph = schema;
            if (graph.getPrefixMapping().getNsPrefixURI("cim") == null) {
                // OpenCGMES needs the prefix, and the store does not keep it.
                graph = GraphFactory.createDefaultGraph();
                schema.stream().forEach(graph::add);
                graph.getPrefixMapping().setNsPrefix("cim", CimGraph.findCimNs(schema));
            }
            var profile = CimProfile.wrap(graph);
            if (profile.isHeaderProfile() || profile.getOwlVersionIris() != null && !profile.getOwlVersionIris().isEmpty()) {
                return profile;
            }
        } catch (IllegalArgumentException | NullPointerException e) {
            // The next line gives the same answer for all files that are not a schema.
        }
        throw new Problem("not-a-schema", Map.of());
    }

    /** @param schemas finds the schemas of the profiles in the header, in the sequence of the administrator */
    static Model readModel(InputStream in, Function<Header, Map<String, Schema>> schemas) {
        var reader = new ModelStream(schemas);
        try {
            // OpenCGMES gets no schemas. Thus each value gets its datatype only in one place.
            new ReaderCIMXML_StAX_SR(ONLY_ERRORS).read(in, reader);
        } catch (RiotException e) {
            throw new Problem("not-cimxml", Map.of("reason", String.valueOf(e.getMessage())));
        }
        return reader.model();
    }

    /** Keeps only the header as a graph. The content goes directly into the form of the store. */
    private static final class ModelStream extends StreamCimXmlToDatasetGraph {

        private final Function<Header, Map<String, Schema>> schemas;
        private Header header;
        private ProfileSplit split;

        private ModelStream(Function<Header, Map<String, Schema>> schemas) {
            this.schemas = schemas;
        }

        /** The header is complete before the first object. A file without an object also needs the split. */
        private ProfileSplit split() {
            if (split == null) {
                header = Header.of(getModelHeader());
                split = new ProfileSplit(schemas.apply(header));
            }
            return split;
        }

        @Override
        public void triple(Triple triple) {
            if (getCurrentContext() == CimXmlDocumentContext.body) {
                split().add(triple);
            } else {
                super.triple(triple);
            }
        }

        private Model model() {
            var content = split();
            return new Model(header, content.graphs(), content.unknown());
        }
    }
}
