package io.github.arnebdt.cimnemom.core.exchange.cimxml;

import de.soptim.opencgmes.cimxml.parser.ReaderCIMXML_StAX_SR;
import de.soptim.opencgmes.cimxml.parser.system.StreamCimXmlToDatasetGraph;
import de.soptim.opencgmes.cimxml.rdfs.CimProfileRegistry;
import java.io.InputStream;
import java.util.function.Consumer;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.riot.RiotException;
import org.apache.jena.riot.system.ErrorHandlerFactory;

/** Reads full models and difference models. The statements go directly to their targets, thus a large file needs no graph in the memory. */
public final class CimXmlReader {

    private static final String WRONG_IRI = "urn:uuid:#";

    private final CimProfileRegistry schemas;
    private final ReaderCIMXML_StAX_SR reader = new ReaderCIMXML_StAX_SR(ErrorHandlerFactory.errorHandlerNoWarnings);

    /** @param schemas they supply the data types. Nobody can add a schema later */
    public CimXmlReader(CimProfileRegistry schemas) {
        this.schemas = schemas;
    }

    /**
     * Read one file. Many threads can use the same reader.
     *
     * @param added    all statements of a full model, or the forward differences
     * @param removed  the reverse differences
     * @param required the preconditions of a difference model
     * @return the header
     * @throws RiotException if this is not CIMXML
     */
    public Graph read(InputStream file, Consumer<Triple> added, Consumer<Triple> removed, Consumer<Triple> required) {
        var target = new StreamCimXmlToDatasetGraph() {
            @Override
            public void triple(Triple triple) {
                var correct = correct(triple);
                switch (getCurrentContext()) {
                    case fullModel, differenceModel -> super.triple(correct);
                    case body, forwardDifferences -> added.accept(correct);
                    case reverseDifferences -> removed.accept(correct);
                    case preconditions -> required.accept(correct);
                }
            }
        };
        reader.read(file, schemas, target);
        var model = target.getCimDatasetGraph();
        if (!model.isFullModel() && !model.isDifferenceModel()) {
            throw new RiotException("The file has no header.");
        }
        return model.getModelHeader();
    }

    /** OpenCGMES reads "_breaker1" as "urn:uuid:#_breaker1" if the identifier is not a UUID. */
    private static Triple correct(Triple triple) {
        var subject = correct(triple.getSubject());
        var object = correct(triple.getObject());
        return subject == triple.getSubject() && object == triple.getObject() ? triple : Triple.create(subject, triple.getPredicate(), object);
    }

    private static Node correct(Node node) {
        if (!node.isURI() || !node.getURI().startsWith(WRONG_IRI)) {
            return node;
        }
        var identifier = node.getURI().substring(WRONG_IRI.length());
        if (!identifier.startsWith("_")) {
            throw new RiotException("An identifier in CIMXML must start with an underscore: " + identifier);
        }
        return NodeFactory.createURI("urn:uuid:" + identifier.substring(1));
    }
}
