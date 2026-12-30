package io.github.arnebdt.cimnemom.nmm.delivery;

import de.soptim.opencgmes.cimxml.CimHeaderVocabulary;
import de.soptim.opencgmes.cimxml.graph.CimHeaderForm;
import io.github.arnebdt.cimnemom.nmm.delivery.DeliveryHeader.Statement;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import org.apache.jena.graph.Node;
import org.apache.jena.vocabulary.RDF;

/**
 * Reads the header of a CIMXML file while the archive receives it. It makes no graph and needs no schema.
 *
 * <p>The header of a full model is before all data. The header of a difference model can continue after the differences. Thus there are two
 * steps.
 */
// [impl->dsn~archive-headers~1]
final class HeaderReader {

    private static final String RDF_NAMESPACE = RDF.getURI();
    /** The parts of a difference model with data. */
    private static final List<String> DATA = List.of("forwardDifferences", "reverseDifferences", "preconditions");
    private static final Instant FIRST = Instant.parse("1000-01-01T00:00:00Z");
    private static final Instant LAST = Instant.parse("9999-01-01T00:00:00Z");

    private final BlockStream in;
    private final ProfileNames names;
    private final int limit;
    private final List<Statement> statements = new ArrayList<>();
    private XMLStreamReader xml;
    private CimHeaderForm form;
    private boolean isDifference;
    private boolean isComplete;
    private String identifier;
    private int characters;

    /** @param limit the largest number of characters of a header */
    HeaderReader(BlockStream in, ProfileNames names, int limit) {
        this.in = in;
        this.names = names;
        this.limit = limit;
    }

    private static XMLInputFactory factory() {
        // The parser of Java. A different one on the class path can have different limits.
        var factory = XMLInputFactory.newDefaultFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        return factory;
    }

    private interface Step {
        void run() throws XMLStreamException, IOException;
    }

    /** @throws UnreadableException if the document is not correct. An error of the connection stays an {@link IOException}. */
    private void run(Step step) throws IOException {
        try {
            step.run();
        } catch (XMLStreamException e) {
            in.requireConnection();
            if (e.getNestedException() instanceof UnreadableException cause) {
                throw cause;
            }
            throw new UnreadableException("The XML is not correct: " + firstLine(e));
        } catch (VersionException e) {
            throw e;
        } catch (RuntimeException e) {
            // The parser puts some errors of a damaged document into other exceptions.
            in.requireConnection();
            throw new UnreadableException("The XML is not correct: " + e.getMessage());
        }
    }

    private static String firstLine(XMLStreamException e) {
        var text = String.valueOf(e.getMessage());
        int message = text.indexOf("Message: ");
        return text.substring(message < 0 ? 0 : message + 9).lines().findFirst().orElse("");
    }

    /** Read the header up to the first data. */
    void start() throws IOException {
        run(() -> {
            in.expect(limit);
            xml = factory().createXMLStreamReader(in);
            if (!nextElement() || !xml.getLocalName().equals("RDF") || !RDF_NAMESPACE.equals(xml.getNamespaceURI())) {
                throw new UnreadableException("The first element is not rdf:RDF.");
            }
            if (!nextElement() || !findForm()) {
                throw new UnreadableException("The first element in rdf:RDF is not the header of a model.");
            }
            var about = xml.getAttributeValue(RDF_NAMESPACE, "about");
            identifier = identifier(about == null ? xml.getAttributeValue(RDF_NAMESPACE, "ID") : about);
            if (identifier == null) {
                throw new UnreadableException("The header has no identifier.");
            }
            readProperties(true);
        });
    }

    /** Read the other part of the header. The parser must not keep one large text of the data in the memory. */
    void finish() throws IOException {
        if (!isComplete) {
            run(() -> readProperties(false));
        }
    }

    private int next() throws XMLStreamException {
        in.expect(limit);
        return xml.next();
    }

    private boolean nextElement() throws XMLStreamException, UnreadableException {
        while (xml.hasNext()) {
            // The limit applies to the complete start of the document.
            int event = xml.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                return true;
            }
            if (event == XMLStreamConstants.DTD) {
                throw new UnreadableException("The document contains a document type. This is not permitted.");
            }
        }
        return false;
    }

    private boolean findForm() {
        var type = xml.getNamespaceURI() + xml.getLocalName();
        for (var candidate : CimHeaderForm.values()) {
            isDifference = type.equals(candidate.differenceType().getURI());
            if (isDifference || type.equals(candidate.fullType().getURI())) {
                form = candidate;
                return true;
            }
        }
        return false;
    }

    /** @param stopAtData true to stop before the first differences */
    private void readProperties(boolean stopAtData) throws XMLStreamException, IOException {
        if (!stopAtData) {
            // The parser is at the start of the first differences.
            skip();
        }
        while (true) {
            int event = stopAtData ? xml.next() : next();
            if (event == XMLStreamConstants.END_ELEMENT) {
                isComplete = true;
                return;
            }
            if (event == XMLStreamConstants.START_ELEMENT) {
                if (isDifference && DATA.contains(xml.getLocalName())) {
                    if (stopAtData) {
                        return;
                    }
                    skip();
                } else {
                    readProperty();
                }
            }
        }
    }

    private void skip() throws XMLStreamException {
        for (int depth = 1; depth > 0; ) {
            int event = next();
            depth += event == XMLStreamConstants.START_ELEMENT ? 1 : event == XMLStreamConstants.END_ELEMENT ? -1 : 0;
        }
    }

    private void readProperty() throws XMLStreamException, UnreadableException {
        var name = xml.getNamespaceURI() + xml.getLocalName();
        var resource = xml.getAttributeValue(RDF_NAMESPACE, "resource");
        var text = new StringBuilder();
        // Only the direct text is a value. The original file contains a nested description.
        for (int depth = 1; depth > 0; ) {
            int event = xml.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                depth++;
            } else if (event == XMLStreamConstants.END_ELEMENT) {
                depth--;
            } else if (depth == 1 && (event == XMLStreamConstants.CHARACTERS || event == XMLStreamConstants.CDATA)) {
                text.append(xml.getTextCharacters(), xml.getTextStart(), xml.getTextLength());
                require(text.length());
            }
        }
        var value = (resource == null ? text.toString() : resource).strip();
        characters += name.length() + value.length();
        require(0);
        if (!value.isEmpty()) {
            statements.add(new Statement(name, value));
        }
    }

    private void require(int more) throws UnreadableException {
        if (characters + more > limit) {
            throw new UnreadableException("The header is larger than " + limit + " bytes (setting nmm.archive.max-header-size).");
        }
    }

    /** The same identifier has more than one form in a file. */
    static String identifier(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        var name = text.strip();
        for (var start : List.of("urn:uuid:", "#", "_")) {
            name = name.startsWith(start) ? name.substring(start.length()) : name;
        }
        // An IRI with a different scheme stays the same.
        return name.contains(":") ? name : "urn:uuid:" + name;
    }

    private List<String> values(Node property) {
        return statements.stream().filter(statement -> statement.name().equals(property.getURI())).map(Statement::value).distinct().toList();
    }

    private String value(Node property) {
        return values(property).stream().findFirst().orElse(null);
    }

    private Instant time(Node property) throws UnreadableException {
        var text = value(property);
        if (text == null) {
            return null;
        }
        try {
            var time = Part.parseTime(text);
            // The database has a smaller range than Java.
            if (time.isAfter(FIRST) && time.isBefore(LAST)) {
                return time;
            }
        } catch (VersionException e) {
            // The next statement tells the problem.
        }
        throw new UnreadableException("The header contains an incorrect time: " + text.substring(0, Math.min(text.length(), 50)));
    }

    DeliveryHeader header() throws UnreadableException {
        var profiles = names.of(Stream.of(CimHeaderVocabulary.PREDICATE_PROFILE, CimHeaderVocabulary.PREDICATE_CONFORMS_TO).flatMap(name -> values(name).stream()).toList(),
                values(CimHeaderForm.PREDICATE_KEYWORD));
        return new DeliveryHeader(identifier, isDifference, value(form.identity()), profiles.isEmpty() ? null : profiles.getFirst(), profiles, time(form.start()),
                form.end() == null ? null : time(form.end()), time(form.created()), value(form.version()), links(form.dependency()), links(form.previous()),
                List.copyOf(statements));
    }

    private List<String> links(Node property) {
        return values(property).stream().map(HeaderReader::identifier).filter(Objects::nonNull).distinct().toList();
    }
}
