package io.github.arnebdt.cimnemom.nmm.model;

import de.soptim.opencgmes.cimxml.parser.ParserCIMXML_StAX_SR;
import de.soptim.opencgmes.cimxml.parser.ReaderCIMXML_StAX_SR;
import de.soptim.opencgmes.cimxml.parser.system.StreamCimXml;
import de.soptim.opencgmes.cimxml.rdfs.CimProfileRegistry;
import io.github.arnebdt.cimnemom.text.RdfTexts;
import io.github.arnebdt.cimnemom.text.TextInput;
import io.github.arnebdt.cimnemom.text.TextLimitException;
import io.github.arnebdt.cimnemom.text.TextLimits;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import javax.xml.XMLConstants;
import javax.xml.namespace.NamespaceContext;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import org.apache.jena.riot.RiotException;
import org.apache.jena.riot.system.ErrorHandler;
import org.apache.jena.vocabulary.RDF;
import org.codehaus.stax2.XMLStreamReader2;
import org.codehaus.stax2.util.StreamReader2Delegate;

/** Gives the content of a CIMXML file to the reader of OpenCGMES, with the limits for each part. */
// [impl->dsn~file-limits~2]
final class LimitedXmlReader extends StreamReader2Delegate {

    /** OpenCGMES has no function for a different XML reader. All tests with a CIMXML file find a new version without this method. */
    private static final MethodHandle PARSE;
    /** The values of rdf:parseType whose content is not one text. */
    private static final Set<String> STRUCTURES = Set.of("Resource", "Collection", "Statements");

    static {
        try {
            PARSE = MethodHandles.privateLookupIn(ParserCIMXML_StAX_SR.class, MethodHandles.lookup()).findVirtual(ParserCIMXML_StAX_SR.class, "parse", MethodType.methodType(void.class));
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    /** The size of the table for the recent names, a power of two */
    private static final int RECENT = 1 << 10;

    private final TextLimits limits = TextLimits.current();
    private final TextInput text;
    private final RdfTexts.Names names;
    /** The names for each prefix. A complete name of an element has the prefix "". */
    private final Map<String, Set<String>> xmlNames = new HashMap<>();
    private int numberOfNames;
    private final String[] recentNames = new String[RECENT];
    private final String[] recentPrefixes = new String[RECENT];
    private final Set<String> bases = new HashSet<>();
    private int depth;
    /** The number of characters in the present value. */
    private long value;
    /** The level of the element whose complete content is one value, or 0. */
    private int literal;
    private NamespaceContext namespaces;

    private LimitedXmlReader(XMLStreamReader2 xml, TextInput text, RdfTexts.Names names) {
        super(xml);
        this.text = text;
        this.names = names;
    }

    static void read(TextInput text, RdfTexts.Names names, CimProfileRegistry profiles, StreamCimXml target, ErrorHandler warnings) {
        LimitedXmlReader xml;
        try {
            text.expectElement();
            // A factory keeps the names of all its files until the end of the process. Thus each file has its own one.
            var factory = ReaderCIMXML_StAX_SR.createXMLInputFactory();
            // OpenCGMES already sets this. The protection must not depend on a different project.
            factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
            factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
            xml = new LimitedXmlReader((XMLStreamReader2) factory.createXMLStreamReader(text), text, names);
        } catch (XMLStreamException e) {
            throw new RiotException("The start of the document is not correct: " + e.getMessage(), e);
        }
        var parser = new ParserCIMXML_StAX_SR(xml, profiles, null, target, warnings);
        target.start();
        try {
            PARSE.invokeExact(parser);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new RiotException(e);
        } finally {
            target.finish();
        }
    }

    @Override
    public int next() throws XMLStreamException {
        int before = getEventType();
        if (before == XMLStreamConstants.START_ELEMENT || before == XMLStreamConstants.END_ELEMENT) {
            text.expectElement();
        } else {
            // The reader first goes to the end of a text or a comment that nobody used.
            text.expectValue();
        }
        int event = super.next();
        if (event == XMLStreamConstants.START_ELEMENT) {
            start();
        } else if (event == XMLStreamConstants.END_ELEMENT) {
            end();
        }
        return event;
    }

    private void start() {
        if (++depth > limits.xmlDepth()) {
            throw new TextLimitException("The XML elements have more than " + limits.xmlDepth() + " levels (setting access.max-xml-depth).");
        }
        add("", getPrefixedName());
        String type = null;
        int attributes = getAttributeCount();
        for (int i = 0; i < attributes; i++) {
            var attribute = getAttributeLocalName(i);
            add(getAttributePrefix(i), attribute);
            if (attribute.equals("parseType") && RDF.getURI().equals(getAttributeNamespace(i))) {
                type = getAttributeValue(i);
            }
        }
        int declarations = getNamespaceCount();
        for (int i = 0; i < declarations; i++) {
            add("xmlns", getNamespacePrefix(i));
        }
        if (literal == 0) {
            value = 0;
            literal = type == null || STRUCTURES.contains(type) ? 0 : depth;
        }
    }

    private void add(String prefix, String name) {
        // The XML reader usually gives the same object for the same name. Then this comparison is much faster than the search in the sets.
        int place = name.hashCode() & RECENT - 1;
        if (name.equals(recentNames[place]) && prefix.equals(recentPrefixes[place])) {
            return;
        }
        recentNames[place] = name;
        recentPrefixes[place] = prefix;
        if (xmlNames.computeIfAbsent(prefix, key -> new HashSet<>()).add(name) && ++numberOfNames > limits.xmlNames()) {
            throw new TextLimitException("The file contains more than " + limits.xmlNames() + " different names of XML elements and attributes (setting access.max-xml-names).");
        }
    }

    private void end() {
        if (literal == 0 || literal == depth) {
            literal = 0;
            value = 0;
        }
        depth--;
    }

    /** The reader of CIMXML connects all texts of an element, also if there are comments between them. */
    @Override
    public String getText() {
        text.expectValue();
        var part = super.getText();
        value += part.length();
        if (value > limits.valueSize()) {
            throw new TextLimitException("One value in this file is larger than " + limits.valueSize() + " characters (setting access.max-value-size).");
        }
        return part;
    }

    @Override
    public String getAttributeValue(String namespace, String name) {
        var result = super.getAttributeValue(namespace, name);
        if (result != null && XMLConstants.XML_NS_URI.equals(namespace) && name.equals("base") && bases.add(result)) {
            names.addBase();
        }
        return result;
    }

    /** The reader uses this only for a part of the file that is one value. It repeats the namespaces in this value. */
    @Override
    public NamespaceContext getNamespaceContext() {
        if (namespaces == null) {
            var known = super.getNamespaceContext();
            namespaces = new NamespaceContext() {
                @Override
                public String getNamespaceURI(String prefix) {
                    var result = known.getNamespaceURI(prefix);
                    names.repeat(result == null ? 0 : result.length());
                    return result;
                }

                @Override
                public String getPrefix(String namespace) {
                    return known.getPrefix(namespace);
                }

                @Override
                public Iterator<String> getPrefixes(String namespace) {
                    return known.getPrefixes(namespace);
                }
            };
        }
        return namespaces;
    }
}
