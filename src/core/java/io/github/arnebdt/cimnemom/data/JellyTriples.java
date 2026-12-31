package io.github.arnebdt.cimnemom.data;

import eu.neverblink.jelly.convert.jena.JenaConverterFactory;
import eu.neverblink.jelly.convert.jena.JenaDecoderConverter;
import eu.neverblink.jelly.convert.jena.JenaEncoderConverter;
import eu.neverblink.jelly.core.JellyConverterFactory;
import eu.neverblink.jelly.core.JellyOptions;
import eu.neverblink.jelly.core.ProtoDecoderConverter;
import eu.neverblink.jelly.core.RdfHandler;
import eu.neverblink.jelly.core.proto.v1.RdfStreamFrame;
import eu.neverblink.jelly.core.utils.IoUtils;
import io.github.arnebdt.cimnemom.version.NodePool;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.io.IOException;
import java.io.InputStream;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import org.apache.jena.datatypes.RDFDatatype;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.riot.RiotException;

/** Reads triples in the format Jelly. The nodes come from a pool, thus equal names do not need more memory. */
// [impl->dsn~node-pool~2]
final class JellyTriples {

    private JellyTriples() {
    }

    /** @param names gets the length of each name that the reader puts together from its two parts. It does this again if the prefix changed. */
    static void read(InputStream in, NodePool pool, IntConsumer names, Consumer<Triple> target) throws IOException {
        var decoder = new Factory(new Converter(pool, names)).anyStatementDecoder(new RdfHandler.AnyStatementHandler<>() {
            @Override
            public void handleTriple(Node subject, Node predicate, Node object) {
                target.accept(Triple.create(subject, predicate, object));
            }

            @Override
            public void handleQuad(Node subject, Node predicate, Node object, Node graph) {
                throw new RiotException("The data contains quads and not only triples.");
            }
        }, JellyOptions.DEFAULT_SUPPORTED_OPTIONS);
        try {
            IoUtils.readStream(in, RdfStreamFrame.getFactory(), decoder::ingestFrame);
        } catch (IOException | RiotException | VersionException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new RiotException(e);
        }
    }

    private static final class Factory extends JellyConverterFactory<Node, RDFDatatype, JenaEncoderConverter, Converter> {

        private final Converter converter;

        private Factory(Converter converter) {
            this.converter = converter;
        }

        @Override
        public JenaEncoderConverter encoderConverter() {
            return JenaConverterFactory.getInstance().encoderConverter();
        }

        @Override
        public Converter decoderConverter() {
            return converter;
        }
    }

    /** The converter of Jelly is final. Thus this class calls it. */
    private record Converter(NodePool pool, IntConsumer names, JenaDecoderConverter jena) implements ProtoDecoderConverter<Node, RDFDatatype> {

        private Converter(NodePool pool, IntConsumer names) {
            this(pool, names, new JenaDecoderConverter());
        }

        @Override
        public Node makeIriNode(String iri) {
            names.accept(iri.length());
            return pool.iri(iri);
        }

        @Override
        public Node makeSimpleLiteral(String text) {
            return pool.share(jena.makeSimpleLiteral(text));
        }

        @Override
        public Node makeLangLiteral(String text, String language) {
            return pool.share(jena.makeLangLiteral(text, language));
        }

        @Override
        public Node makeDirLangLiteral(String text, String language, eu.neverblink.jelly.core.proto.v1.RdfBaseDirection direction) {
            return pool.share(jena.makeDirLangLiteral(text, language, direction));
        }

        @Override
        public Node makeDtLiteral(String text, RDFDatatype type) {
            return pool.share(jena.makeDtLiteral(text, type));
        }

        @Override
        public RDFDatatype makeDatatype(String iri) {
            return jena.makeDatatype(iri);
        }

        @Override
        public Node makeBlankNode(String label) {
            return pool.share(jena.makeBlankNode(label));
        }

        @Override
        public Node makeTripleNode(Node subject, Node predicate, Node object) {
            return jena.makeTripleNode(subject, predicate, object);
        }

        @Override
        public Node makeDefaultGraphNode() {
            return jena.makeDefaultGraphNode();
        }
    }
}
