package io.github.arnebdt.cimnemom.text;

import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import org.apache.jena.datatypes.RDFDatatype;
import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.riot.system.FactoryRDFCaching;
import org.apache.jena.riot.system.StreamRDF;
import org.apache.jena.riot.system.StreamRDFLib;
import org.apache.jena.riot.system.StreamRDFWrapper;
import org.apache.jena.sparql.core.Quad;

/** Reads RDF of a client with the limits for its names, for its parts and for the warnings in the log. */
// [impl->dsn~name-growth~3]
// [impl->dsn~file-limits~2]
public final class RdfTexts {

    private RdfTexts() {
    }

    /**
     * Read a text into a graph.
     *
     * @param name the name of the text for the log
     * @param base the base for relative names, or null
     */
    public static void read(InputStream in, String name, Graph graph, Lang format, String base) {
        try (var request = new RequestTexts(name)) {
            read(in, request, name, StreamRDFLib.graph(graph), format, base);
        }
    }

    /** @param request the limits for all texts of the request */
    public static void read(InputStream in, RequestTexts request, String name, StreamRDF out, Lang format, String base) {
        var text = new TextInput(in, request);
        // Not all readers make their names with the factory.
        var names = new Names(text, false);
        // Jelly contains the size of each part, and many statements are in one part. The other readers have no limit for a value.
        boolean hasParts = Lang.TURTLE.equals(format) || Lang.NTRIPLES.equals(format) || Lang.RDFXML.equals(format);
        if (hasParts) {
            text.expectValue();
        }
        RDFParser.source(Lang.RDFXML.equals(format) ? new Bases(text, names.limit) : text).errorHandler(request.warnings(name)).forceLang(format).base(base).factory(new CountedNames(text))
                .parse(new StreamRDFWrapper(out) {
                    @Override
                    public void triple(Triple triple) {
                        names.add(triple);
                        next();
                        super.triple(triple);
                    }

                    @Override
                    public void quad(Quad quad) {
                        names.add(quad);
                        next();
                        super.quad(quad);
                    }

                    private void next() {
                        if (hasParts) {
                            text.expectValue();
                        }
                    }
                });
    }

    /** All literals share the names of the usual datatypes. For a number such as 5, the reader makes no name. */
    private static int length(RDFDatatype datatype) {
        return datatype instanceof XSDDatatype ? 0 : datatype.getURI().length();
    }

    /** Finds each different base of an RDF/XML text. In XML, the name of this attribute has only one form. */
    private static final class Bases extends FilterInputStream {
        private static final String NAME = "xml:base";
        /** The first character of an XML document in the encodings of IBM. Their other characters also have different numbers. */
        private static final int IBM = 0x4c;
        private static final long FACTOR = 0x9e3779b97f4a7c15L;

        private final NameLimit limit;
        private final long start = ThreadLocalRandom.current().nextLong();
        private final Set<Long> known = new HashSet<>();
        private boolean isStarted;
        private int matched;
        private int quote;
        private long hash;

        Bases(InputStream in, NameLimit limit) {
            super(in);
            this.limit = limit;
        }

        @Override
        public int read() throws IOException {
            int value = super.read();
            if (value >= 0) {
                accept(value);
            }
            return value;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            int number = super.read(buffer, offset, length);
            for (int i = 0; i < number; i++) {
                accept(buffer[offset + i] & 0xff);
            }
            return number;
        }

        private void accept(int c) {
            if (!isStarted) {
                isStarted = true;
                if (c == IBM) {
                    throw new VersionException(Code.INVALID, "The service cannot read the encoding of this file. Use UTF-8.");
                }
            }
            // UTF-16 and UTF-32 fill the numbers of the usual characters with zeros.
            if (c == 0) {
                return;
            }
            if (matched < NAME.length()) {
                matched = c == NAME.charAt(matched) ? matched + 1 : c == NAME.charAt(0) ? 1 : 0;
            } else if (quote == 0) {
                if (c == '"' || c == '\'') {
                    quote = c;
                    hash = start;
                } else if (c != '=' && c > ' ') {
                    matched = 0;
                }
            } else if (c == quote) {
                if (known.add(hash)) {
                    limit.addBase();
                }
                matched = 0;
                quote = 0;
            } else {
                hash = (hash ^ c) * FACTOR;
                hash ^= hash >>> 32;
            }
        }
    }

    /** Counts each name that a reader makes, also if a statement before it has the same name. The reader then needs the time again. */
    private static final class CountedNames extends FactoryRDFCaching {
        private final NameLimit limit;

        CountedNames(TextInput text) {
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
        private final TextLimits limits = TextLimits.current();
        private final boolean countsAll;
        private Node graph;
        private Node subject;
        private Node predicate;
        private Node object;

        /** @param countsAll also count a name that a statement shares with the one before it. A format such as Turtle does not repeat it in the text. */
        public Names(TextInput text, boolean countsAll) {
            this.countsAll = countsAll;
            limit = new NameLimit(text::bytes);
        }

        /** The length of names that the reader repeats in a value. */
        public void repeat(int characters) {
            limit.add(characters);
        }

        /** The text contains a base for the first time. */
        public void addBase() {
            limit.addBase();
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
                if (node.getLiteralLexicalForm().length() > limits.valueSize()) {
                    throw TextInput.valueTooLarge(limits);
                }
            } else if (node.isTripleTerm()) {
                add(node.getTriple().getSubject());
                add(node.getTriple().getPredicate());
                add(node.getTriple().getObject());
            }
        }
    }
}
