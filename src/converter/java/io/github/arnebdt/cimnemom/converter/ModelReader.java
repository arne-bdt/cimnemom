package io.github.arnebdt.cimnemom.converter;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/** Reads one CIMXML file object by object. It never keeps more than one object in the memory. */
// [impl->dsn~conversion-streams~1]
final class ModelReader {
    static final String RDF = "http://www.w3.org/1999/02/22-rdf-syntax-ns#";
    static final String MD = "http://iec.ch/TC57/61970-552/ModelDescription/1#";
    private static final String XML = "http://www.w3.org/XML/1998/namespace";

    interface Visitor {
        void header(Header header);

        void object(ModelObject object);
    }

    private final String file;
    private final Map<String, Map<String, String>> names = new HashMap<>();
    /** The prefixes of the namespaces that are not from CGMES. */
    final Map<String, String> prefixes = new TreeMap<>();
    /** The versions whose namespaces are in the file. */
    final java.util.EnumSet<CgmesVersion> versions = java.util.EnumSet.noneOf(CgmesVersion.class);
    /** The statements with a European name in the CIM namespace (rule M7). */
    final Map<String, Integer> corrected = new TreeMap<>();
    /** The objects and references with a different form of the identifier (rule I3). */
    int otherForms;

    private ModelReader(String file) {
        this.file = file;
    }

    static ModelReader read(Source source, InputStream input, Visitor visitor) throws IOException {
        var reader = new ModelReader(source.name());
        // The parser of Java. A different one on the class path can have different limits.
        var factory = XMLInputFactory.newDefaultFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        factory.setProperty(XMLInputFactory.IS_COALESCING, true);
        // Without a document type, the only entities are such as &amp;. The parser counts them, and stops after 100,000 of them.
        factory.setProperty("jdk.xml.maxGeneralEntitySizeLimit", "0");
        factory.setProperty("jdk.xml.totalEntitySizeLimit", "0");
        XMLStreamReader xml = null;
        try {
            xml = factory.createXMLStreamReader(input);
            reader.document(xml, visitor);
            return reader;
        } catch (XMLStreamException e) {
            // The parser puts an input error into its own exception.
            if (e.getNestedException() instanceof IOException cause && !(cause instanceof java.io.CharConversionException)) {
                throw cause;
            }
            var place = e.getLocation() == null ? "" : " in line " + e.getLocation().getLineNumber();
            throw new ConversionException(null, source.name(), "the XML is damaged" + place + ": " + firstLine(e), e);
        } finally {
            if (xml != null) {
                try {
                    xml.close();
                } catch (XMLStreamException e) {
                    // The input stream is closed by the caller.
                }
            }
        }
    }

    private static String firstLine(XMLStreamException e) {
        var text = String.valueOf(e.getMessage());
        int message = text.indexOf("Message: ");
        text = message < 0 ? text : text.substring(message + 9);
        return text.lines().findFirst().orElse("");
    }

    private ConversionException damaged(XMLStreamReader xml, String message) {
        return new ConversionException(null, file, message + " in line " + xml.getLocation().getLineNumber());
    }

    private void document(XMLStreamReader xml, Visitor visitor) throws XMLStreamException {
        while (xml.next() != XMLStreamConstants.START_ELEMENT) {
            // A comment before the first element.
        }
        if (!xml.getLocalName().equals("RDF") || !RDF.equals(xml.getNamespaceURI())) {
            throw damaged(xml, "the first element is not rdf:RDF");
        }
        prefixes(xml);
        boolean header = false;
        for (int event = xml.next(); event != XMLStreamConstants.END_DOCUMENT; event = xml.next()) {
            if (event != XMLStreamConstants.START_ELEMENT) {
                continue;
            }
            if (!header && xml.getLocalName().equals("DifferenceModel")) {
                throw new ConversionException(Rule.H8, file, "only full models are possible, but this is a difference model");
            }
            if (MD.equals(xml.getNamespaceURI())) {
                if (header || !xml.getLocalName().equals("FullModel")) {
                    throw damaged(xml, header ? "a second header" : "only full models are possible, but this is md:" + xml.getLocalName());
                }
                header = true;
                var object = object(xml);
                visitor.header(new Header(object.id, object.properties));
            } else if (!header) {
                throw damaged(xml, "the first object is not the header md:FullModel, but " + xml.getLocalName());
            } else {
                visitor.object(object(xml));
            }
        }
        if (!header) {
            throw new ConversionException(null, file, "the file contains no header md:FullModel");
        }
    }

    private void prefixes(XMLStreamReader xml) {
        for (int i = 0; i < xml.getNamespaceCount(); i++) {
            if (xml.getNamespaceURI(i) != null) {
                // A default namespace has no prefix. The writer then makes one.
                prefixes.merge(xml.getNamespaceURI(i), xml.getNamespacePrefix(i) == null ? "" : xml.getNamespacePrefix(i),
                        (one, two) -> one.isEmpty() ? two : one);
            }
        }
    }

    private ModelObject object(XMLStreamReader xml) throws XMLStreamException {
        prefixes(xml);
        var type = name(xml.getNamespaceURI(), xml.getLocalName(), true);
        var id = xml.getAttributeValue(RDF, "ID");
        var about = xml.getAttributeValue(RDF, "about");
        if (id == null && about == null) {
            throw damaged(xml, "an object without rdf:ID and rdf:about");
        }
        for (int i = 0; i < xml.getAttributeCount(); i++) {
            var local = xml.getAttributeLocalName(i);
            if (!RDF.equals(xml.getAttributeNamespace(i)) || !local.equals(id == null ? "about" : "ID")) {
                throw damaged(xml, "the attribute " + local + " of an object of the class " + type + " is not possible in CIMXML");
            }
        }
        if (id == null ? !about.startsWith("#_") && !type.startsWith("md:") : !id.startsWith("_")) {
            otherForms++;
        }
        var object = new ModelObject(type, Identifiers.strip(id == null ? about : id), id != null);
        while (xml.next() != XMLStreamConstants.END_ELEMENT) {
            if (xml.getEventType() == XMLStreamConstants.START_ELEMENT) {
                object.properties.add(property(xml));
            } else if (xml.getEventType() == XMLStreamConstants.CHARACTERS && !xml.isWhiteSpace()) {
                throw damaged(xml, "text outside of a property");
            }
        }
        return object;
    }

    private Property property(XMLStreamReader xml) throws XMLStreamException {
        prefixes(xml);
        var name = name(xml.getNamespaceURI(), xml.getLocalName(), false);
        var resource = xml.getAttributeValue(RDF, "resource");
        String attribute = null;
        for (int i = 0; i < xml.getAttributeCount(); i++) {
            var namespace = xml.getAttributeNamespace(i);
            var local = xml.getAttributeLocalName(i);
            if (XML.equals(namespace) && local.equals("lang")) {
                attribute = "xml:lang=" + xml.getAttributeValue(i);
            } else if (RDF.equals(namespace) && local.equals("datatype")) {
                attribute = "rdf:datatype=" + xml.getAttributeValue(i);
            } else if (!(RDF.equals(namespace) && local.equals("resource"))) {
                throw damaged(xml, "the attribute " + local + " of " + name + " is not possible in CIMXML");
            }
        }
        StringBuilder more = null;
        String text = "";
        while (xml.next() != XMLStreamConstants.END_ELEMENT) {
            if (xml.getEventType() == XMLStreamConstants.START_ELEMENT) {
                var item = Items.property(name);
                if (item == null || item.rule() != Rule.C4 || resource != null || attribute != null || !(more == null ? text : more.toString()).isBlank()) {
                    throw damaged(xml, "an element in the property " + name);
                }
                return new Property(name, Property.Kind.XML, elements(xml, name), null);
            }
            if (xml.isCharacters()) {
                if (text.isEmpty() && more == null) {
                    text = xml.getText();
                } else {
                    more = more == null ? new StringBuilder(text) : more;
                    more.append(xml.getText());
                }
            }
        }
        if (resource == null) {
            return new Property(name, Property.Kind.TEXT, more == null ? text : more.toString(), attribute);
        }
        if (!(more == null ? text : more.toString()).isBlank()) {
            throw damaged(xml, "a text and a reference in the property " + name);
        }
        if (!resource.contains(":") && !resource.contains("#") && !resource.startsWith("_")) {
            throw damaged(xml, "the reference " + resource + " of the property " + name + " is not possible in CIMXML");
        }
        if (resource.startsWith("#") || resource.startsWith("urn:uuid:") || resource.startsWith("_")) {
            if (!resource.startsWith("#_") && !name.startsWith("md:")) {
                otherForms++;
            }
            return Property.object(name, Identifiers.strip(resource));
        }
        int hash = resource.lastIndexOf('#') + 1;
        for (var version : CgmesVersion.values()) {
            if (hash == version.cim.length() && resource.startsWith(version.cim)) {
                versions.add(version);
                return Property.name(name, cached(version.cim, resource.substring(hash), "cim:"));
            }
            if (hash == version.european.length() && resource.startsWith(version.european)) {
                versions.add(version);
                return Property.name(name, cached(version.european, resource.substring(hash), "eu:"));
            }
        }
        return new Property(name, Property.Kind.IRI, resource, null);
    }

    /** Reads the elements of an address as they are (rule C4). The names get the prefixes of the output. */
    private String elements(XMLStreamReader xml, String property) throws XMLStreamException {
        var out = new java.io.StringWriter();
        var open = new java.util.ArrayDeque<String>();
        var text = new StringBuilder();
        boolean leaf = true;
        try {
            for (int event = xml.getEventType(); event != XMLStreamConstants.END_ELEMENT || !open.isEmpty(); event = xml.next()) {
                if (event == XMLStreamConstants.START_ELEMENT) {
                    var name = xml.getNamespaceURI() == null ? "" : name(xml.getNamespaceURI(), xml.getLocalName(), false);
                    if (!name.startsWith("cim:") && !name.startsWith("eu:") || xml.getAttributeCount() > 0 || !text.toString().isBlank()) {
                        throw damaged(xml, "the content of the property " + property + " is not possible in CIMXML");
                    }
                    text.setLength(0);
                    open.push(name);
                    out.write("<" + name + ">");
                    leaf = true;
                } else if (event == XMLStreamConstants.END_ELEMENT) {
                    if (leaf) {
                        ModelWriter.escape(out, text.toString(), false);
                    } else if (!text.toString().isBlank()) {
                        throw damaged(xml, "a text between the elements of the property " + property);
                    }
                    text.setLength(0);
                    out.write("</" + open.pop() + ">");
                    leaf = false;
                } else if (xml.isCharacters()) {
                    text.append(xml.getText());
                }
            }
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        if (!text.toString().isBlank()) {
            throw damaged(xml, "a text between the elements of the property " + property);
        }
        return out.toString();
    }

    private String name(String namespace, String local, boolean type) throws XMLStreamException {
        if (namespace == null) {
            throw new ConversionException(null, file, "the element " + local + " has no namespace");
        }
        for (var version : CgmesVersion.values()) {
            if (namespace.equals(version.cim)) {
                versions.add(version);
                var name = cached(namespace, local, "cim:");
                // The rule M7: the name exists only in the European namespace.
                if ((type ? Items.type(name) : Items.property(name)) == null) {
                    var european = "eu:" + local;
                    if ((type ? Items.type(european) : Items.property(european)) != null) {
                        corrected.merge(name, 1, Integer::sum);
                        return european.intern();
                    }
                }
                return name;
            }
            if (namespace.equals(version.european)) {
                versions.add(version);
                return cached(namespace, local, "eu:");
            }
        }
        return cached(namespace, local, namespace.equals(RDF) ? "rdf:" : namespace.equals(MD) ? "md:" : "{" + namespace + "}");
    }

    private String cached(String namespace, String local, String prefix) {
        return names.computeIfAbsent(namespace, key -> new HashMap<>()).computeIfAbsent(local, key -> (prefix + key).intern());
    }
}
