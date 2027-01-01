package io.github.arnebdt.cimnemom.nmm.model;

import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVPrinter;
import org.apache.commons.csv.CSVRecord;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.vocabulary.DCTerms;

/**
 * The names that a different system uses for the objects of one authority, for example the numbers of a GIS. Each list is one
 * graph, and each name is one statement with the property dcterms:identifier.
 */
// [impl->dsn~external-names~1]
public final class ExternalNames {

    /** The start of the names of the graphs. The system and the authority come after it. */
    public static final String START = "cgmes:names:";
    static final String OBJECT = "Identifier";
    static final String NAME = "External name";
    private static final int MAX_LENGTH = 500;
    private static final int MAX_PROBLEMS = 20;
    /** The service finds the separator in this part of the first line. */
    private static final int LONGEST_LINE = 1 << 13;
    private static final Pattern SYSTEM = Pattern.compile("[A-Za-z0-9._-]{1,50}");
    private static final Pattern UUID = Pattern.compile("(?i)(?:urn:uuid:|#?_)?([0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12})");
    private static final Pattern IRI = Pattern.compile("(?:https?|urn):[^\\s<>\"{}|\\\\^`]+");
    /** A spreadsheet can execute these texts as a formula. A negative number is not a formula. */
    private static final Pattern FORMULA = Pattern.compile("(?s)'*[=+@\\t\\r].*|'*-(?![\\d.,]*(?:[eE][+-]?\\d+)?\\z).*|'+-.*");

    private ExternalNames() {
    }

    public static Node graph(String system, String authority) {
        if (!SYSTEM.matcher(system).matches()) {
            throw new VersionException(Code.INVALID, "The name of the system can contain only letters, numbers, dots, hyphens and underscores.");
        }
        return NodeFactory.createURI(START + system + ":" + Part.owner(authority));
    }

    /**
     * Read a CSV file with the columns "Identifier" and "External name". Other columns and lines without an external name have no
     * effect. Thus a user can complete a table that contains more data.
     */
    public static Graph read(InputStream in) throws IOException {
        try {
            // The decoder of a reader with a name replaces incorrect characters. This one gives an error.
            return read(new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8.newDecoder()), LONGEST_LINE));
        } catch (CharacterCodingException e) {
            throw noText();
        }
    }

    private static VersionException noText() {
        return new VersionException(Code.INVALID, "The file does not use the encoding UTF-8. In Excel, select the file type \"CSV UTF-8\" to save it.");
    }

    /** The service does not keep the text, because the graph also needs memory. */
    private static Graph read(BufferedReader text) throws IOException {
        text.mark(1);
        if (text.read() != '\ufeff') {
            text.reset();
        }
        text.mark(LONGEST_LINE);
        var start = new char[LONGEST_LINE];
        int length = 0;
        // One reading can supply only the first bytes that come from the network.
        for (int more = 0; more >= 0 && length < start.length && !hasLineEnd(start, length); length += Math.max(more, 0)) {
            more = text.read(start, length, start.length - length);
        }
        text.reset();
        var first = new String(start, 0, length).lines().findFirst().orElse("").replaceAll("\"[^\"]*\"", "");
        var separator = List.of(',', ';', '\t').stream().max(Comparator.comparingLong(mark -> first.chars().filter(c -> c == mark).count())).orElseThrow();
        var graph = GraphMemFactory.createDefaultGraphSameTerm();
        var problems = new ArrayList<String>();
        try (var parser = CSVParser.parse(text, CSVFormat.DEFAULT.builder().setDelimiter(separator).get())) {
            int object = -1;
            int name = -1;
            for (var line : parser) {
                if (line.getRecordNumber() == 1) {
                    object = column(line, OBJECT);
                    name = column(line, NAME);
                    continue;
                }
                var value = name < line.size() ? unescape(line.get(name)).strip() : "";
                if (value.isEmpty()) {
                    continue;
                }
                var iri = object < line.size() ? identifier(line.get(object).strip()) : null;
                if (iri == null) {
                    problems.add("Line " + parser.getCurrentLineNumber() + " has no identifier of an object.");
                } else if (value.length() > MAX_LENGTH) {
                    problems.add("The name in line " + parser.getCurrentLineNumber() + " has more than " + MAX_LENGTH + " characters.");
                } else {
                    graph.add(NodeFactory.createURI(iri), DCTerms.identifier.asNode(), NodeFactory.createLiteralString(value));
                }
                if (problems.size() == MAX_PROBLEMS) {
                    break;
                }
            }
        } catch (UncheckedIOException | IOException e) {
            if (e instanceof CharacterCodingException || e.getCause() instanceof CharacterCodingException) {
                throw noText();
            }
            throw new VersionException(Code.INVALID, "This is not a correct CSV file: " + e.getMessage());
        }
        if (!problems.isEmpty()) {
            throw new VersionException(Code.INVALID, String.join(" ", problems));
        }
        if (graph.isEmpty()) {
            throw new VersionException(Code.INVALID, "The file contains no external name.");
        }
        return graph;
    }

    private static boolean hasLineEnd(char[] text, int length) {
        for (int i = 0; i < length; i++) {
            if (text[i] == '\n' || text[i] == '\r') {
                return true;
            }
        }
        return false;
    }

    private static int column(CSVRecord line, String name) {
        for (int i = 0; i < line.size(); i++) {
            if (line.get(i).strip().equalsIgnoreCase(name)) {
                return i;
            }
        }
        throw new VersionException(Code.INVALID, "The first line must contain the columns \"" + OBJECT + "\" and \"" + NAME + "\".");
    }

    private static String identifier(String text) {
        var uuid = UUID.matcher(text);
        return uuid.matches() ? "urn:uuid:" + uuid.group(1).toLowerCase(Locale.ROOT) : IRI.matcher(text).matches() ? text : null;
    }

    private static String unescape(String text) {
        return text.startsWith("'") && FORMULA.matcher(text).matches() ? text.substring(1) : text;
    }

    /** Write the same form that the server reads, sorted by the object and the name. */
    public static byte[] write(Graph graph) {
        var out = new StringBuilder("\ufeff");
        try (var printer = new CSVPrinter(out, CSVFormat.DEFAULT)) {
            printer.printRecord(OBJECT, NAME);
            var rows = graph.stream(Node.ANY, DCTerms.identifier.asNode(), Node.ANY).filter(triple -> triple.getObject().isLiteral())
                    .sorted(Comparator.comparing((Triple triple) -> triple.getSubject().toString()).thenComparing(triple -> triple.getObject().getLiteralLexicalForm())).toList();
            for (var row : rows) {
                var name = row.getObject().getLiteralLexicalForm();
                printer.printRecord(row.getSubject().toString(), FORMULA.matcher(name).matches() ? "'" + name : name);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }
}
