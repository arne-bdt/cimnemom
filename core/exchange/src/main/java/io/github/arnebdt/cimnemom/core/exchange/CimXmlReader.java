package io.github.arnebdt.cimnemom.core.exchange;

import de.soptim.opencgmes.cimxml.graph.CimModelHeader;
import de.soptim.opencgmes.cimxml.parser.ReaderCIMXML_StAX_SR;
import de.soptim.opencgmes.cimxml.parser.system.StreamCimXmlToDatasetGraph;
import de.soptim.opencgmes.cimxml.rdfs.CimProfileRegistry;
import java.io.InputStream;
import java.util.function.Function;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.riot.RiotException;
import org.apache.jena.riot.system.ErrorHandlerFactory;

/** Reads full models and difference models. The statements go directly to their target, thus a large file needs no graph in the memory. */
public final class CimXmlReader {

    /** Gets the content of one file. */
    public interface Target {

        /** A statement of a full model, or of the forward differences. */
        void add(Triple triple);

        /** A statement of the reverse differences, or of the preconditions. */
        void remove(Triple triple);
    }

    private static final String WRONG_IRI = "urn:uuid:#";

    private CimXmlReader() {
    }

    /**
     * @param schemas supply the datatypes. Null if the target adds them itself
     * @param start   makes the target before the first statement of the content. Its parameter is null if the file has no header
     * @throws RiotException if this is not CIMXML
     */
    public static <T extends Target> T read(InputStream file, CimProfileRegistry schemas, Function<CimModelHeader, T> start) {
        var stream = new ToTarget<>(start);
        // An error becomes an exception. A usual warning is that a file is not exactly as OpenCGMES expects it.
        var reader = new ReaderCIMXML_StAX_SR(ErrorHandlerFactory.errorHandlerSimple());
        if (schemas == null) {
            reader.read(file, stream);
        } else {
            reader.read(file, schemas, stream);
        }
        return stream.target();
    }

    /** Keeps only the header as a graph. */
    private static final class ToTarget<T extends Target> extends StreamCimXmlToDatasetGraph {

        private final Function<CimModelHeader, T> start;
        private T target;

        private ToTarget(Function<CimModelHeader, T> start) {
            this.start = start;
        }

        /** The header is complete before the first statement of the content. A file without content also needs this call. */
        private T target() {
            if (target == null) {
                var file = getCimDatasetGraph();
                target = start.apply(file.isFullModel() || file.isDifferenceModel() ? getModelHeader() : null);
            }
            return target;
        }

        @Override
        public void triple(Triple triple) {
            var correct = correct(triple);
            switch (getCurrentContext()) {
                case fullModel, differenceModel -> super.triple(correct);
                case body, forwardDifferences -> target().add(correct);
                case reverseDifferences, preconditions -> target().remove(correct);
            }
        }
    }

    /** OpenCGMES reads "#_breaker1" as "urn:uuid:#_breaker1" if the identifier is not a UUID. */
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
