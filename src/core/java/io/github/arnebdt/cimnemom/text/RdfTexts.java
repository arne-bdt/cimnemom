package io.github.arnebdt.cimnemom.text;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.function.UnaryOperator;
import org.apache.jena.datatypes.RDFDatatype;
import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.riot.RDFParserBuilder;
import org.apache.jena.riot.system.FactoryRDFCaching;
import org.apache.jena.riot.system.StreamRDF;
import org.apache.jena.riot.system.StreamRDFLib;
import org.apache.jena.riot.system.StreamRDFWrapper;
import org.apache.jena.sparql.core.Quad;

/** Reads RDF of a client with the limits for its names and for the warnings in the log. */
// [impl->dsn~name-growth~1]
public final class RdfTexts {

    private RdfTexts() {
    }

    /**
     * Read a text into a graph.
     *
     * @param name    the name of the text for the log
     * @param options selects the format and the base
     */
    public static void read(InputStream in, String name, Graph graph, UnaryOperator<RDFParserBuilder> options) {
        read(in, name, StreamRDFLib.graph(graph), options);
    }

    public static void read(InputStream in, String name, StreamRDF out, UnaryOperator<RDFParserBuilder> options) {
        var text = new CountedInput(in);
        // Not all readers make their names with the factory.
        var names = new Names(text, false);
        try (var warnings = new Warnings(name)) {
            options.apply(RDFParser.source(text).errorHandler(warnings)).factory(new CountedNames(text)).parse(new StreamRDFWrapper(out) {
                @Override
                public void triple(Triple triple) {
                    names.add(triple);
                    super.triple(triple);
                }

                @Override
                public void quad(Quad quad) {
                    names.add(quad);
                    super.quad(quad);
                }
            });
        }
    }

    /** All literals share the names of the usual datatypes. For a number such as 5, the reader makes no name. */
    private static int length(RDFDatatype datatype) {
        return datatype instanceof XSDDatatype ? 0 : datatype.getURI().length();
    }

    /** Counts the bytes of a text. */
    public static final class CountedInput extends FilterInputStream {
        private long bytes;

        public CountedInput(InputStream in) {
            super(in);
        }

        @Override
        public int read() throws IOException {
            int value = super.read();
            bytes += value < 0 ? 0 : 1;
            return value;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            int number = super.read(buffer, offset, length);
            bytes += Math.max(number, 0);
            return number;
        }

        long bytes() {
            return bytes;
        }
    }

    /** Counts each name that a reader makes, also if a statement before it has the same name. The reader then needs the time again. */
    private static final class CountedNames extends FactoryRDFCaching {
        private final NameLimit limit;

        CountedNames(CountedInput text) {
            limit = new NameLimit(text::bytes);
        }

        @Override
        public Node createURI(String name) {
            limit.add(name.length());
            return super.createURI(name);
        }

        @Override
        public Node createTypedLiteral(String text, RDFDatatype datatype) {
            limit.add(length(datatype));
            return super.createTypedLiteral(text, datatype);
        }
    }

    /** Counts the names of the statements. */
    public static final class Names {
        private final NameLimit limit;
        private final boolean countsAll;
        private Node graph;
        private Node subject;
        private Node predicate;
        private Node object;

        /** @param countsAll also count a name that a statement shares with the one before it. A format such as Turtle does not repeat it in the text. */
        public Names(CountedInput text, boolean countsAll) {
            this.countsAll = countsAll;
            limit = new NameLimit(text::bytes);
        }

        public void add(Triple triple) {
            add(triple.getSubject(), triple.getPredicate(), triple.getObject());
        }

        public void add(Quad quad) {
            if (countsAll || quad.getGraph() != graph) {
                graph = quad.getGraph();
                add(graph);
            }
            add(quad.getSubject(), quad.getPredicate(), quad.getObject());
        }

        private void add(Node s, Node p, Node o) {
            if (countsAll || s != subject) {
                subject = s;
                add(s);
            }
            if (countsAll || p != predicate) {
                predicate = p;
                add(p);
            }
            if (countsAll || o != object) {
                object = o;
                add(o);
            }
        }

        private void add(Node node) {
            if (node == null) {
                return;
            }
            if (node.isURI()) {
                limit.add(node.getURI().length());
            } else if (node.isLiteral()) {
                limit.add(length(node.getLiteralDatatype()));
            } else if (node.isTripleTerm()) {
                add(node.getTriple().getSubject());
                add(node.getTriple().getPredicate());
                add(node.getTriple().getObject());
            }
        }
    }
}
