package io.github.arnebdt.cimnemom.converter;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Element;

/** Writes small CIMXML files for the tests, and reads the results with a parser that the converter does not use. */
final class Cim {
    static final CgmesVersion V2 = CgmesVersion.V2_4_15;
    static final CgmesVersion V3 = CgmesVersion.V3_0;
    private static final String RDF = "http://www.w3.org/1999/02/22-rdf-syntax-ns#";
    private static final String MD = "http://iec.ch/TC57/61970-552/ModelDescription/1#";

    private Cim() {
    }

    /** @return a UUID that is always the same for one name */
    static String id(String name) {
        return UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)).toString();
    }

    /** One object, for example object("cim:Line a", "cim:Line.Region #r", "cim:IdentifiedObject.name L1"). "about cim:..." describes an object. */
    static String object(String head, String... properties) {
        boolean about = head.startsWith("about ");
        var parts = (about ? head.substring(6) : head).split(" ");
        var text = new StringBuilder("<" + parts[0] + (about ? " rdf:about=\"#_" : " rdf:ID=\"_") + id(parts[1]) + "\">\n");
        for (var property : properties) {
            var name = property.substring(0, property.indexOf(' '));
            var value = property.substring(property.indexOf(' ') + 1);
            if (value.startsWith("#")) {
                text.append("<" + name + " rdf:resource=\"#_" + id(value.substring(1)) + "\"/>\n");
            } else if (value.startsWith("cim:") || value.startsWith("eu:")) {
                text.append("<" + name + " rdf:resource=\"&" + value.replaceFirst(":", ";") + "\"/>\n");
            } else {
                text.append("<" + name + ">" + value + "</" + name + ">\n");
            }
        }
        return text + "</" + parts[0] + ">\n";
    }

    static String profile(CgmesVersion version, ModelKind kind) {
        return ModelKind.iri(version, kind.name());
    }

    static String header(String model, String profile, String... dependencies) {
        var text = new StringBuilder("<md:FullModel rdf:about=\"urn:uuid:" + id(model) + "\">\n<md:Model.created>2026-01-01T00:00:00Z</md:Model.created>\n"
                + "<md:Model.scenarioTime>2026-01-01T10:30:00Z</md:Model.scenarioTime>\n<md:Model.version>1</md:Model.version>\n"
                + "<md:Model.modelingAuthoritySet>http://example.org/A</md:Model.modelingAuthoritySet>\n<md:Model.profile>" + profile + "</md:Model.profile>\n");
        for (var dependency : dependencies) {
            text.append("<md:Model.DependentOn rdf:resource=\"urn:uuid:" + id(dependency) + "\"/>\n");
        }
        return text + "</md:FullModel>\n";
    }

    static String document(CgmesVersion version, String header, String... objects) {
        var text = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<rdf:RDF xmlns:rdf=\"" + RDF + "\" xmlns:md=\"" + MD + "\" xmlns:cim=\"" + version.cim
                + "\" xmlns:eu=\"" + version.european + "\" xmlns:own=\"http://example.org/own#\">\n" + header + String.join("", objects) + "</rdf:RDF>\n";
        return text.replace("&cim;", version.cim).replace("&eu;", version.european);
    }

    static FileIndex index(String name, String document) {
        try {
            return new CgmesConverter(Options.WORKING_DATA).index(Source.of(name, document.getBytes(StandardCharsets.UTF_8)));
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    /** @return a file with a standard header. The name of the model is equal to the kind */
    static FileIndex file(CgmesVersion version, ModelKind kind, String... objects) {
        return index(kind + ".xml", document(version, header(kind.name(), profile(version, kind)), objects));
    }

    /** The result of one conversion. */
    record Result(ConversionRecord record, byte[] bytes, Map<String, Map<String, List<String>>> objects, Map<String, List<String>> header) {
        /** @return the first value of a property, or null. The class has the name "type" */
        String value(String object, String property) {
            var values = values(object, property);
            return values.isEmpty() ? null : values.getFirst();
        }

        List<String> values(String object, String property) {
            return objects.getOrDefault(object.contains("-") && object.length() == 36 ? object : id(object), Map.of()).getOrDefault(property, List.of());
        }

        boolean contains(String object) {
            return objects.containsKey(object.contains("-") && object.length() == 36 ? object : id(object));
        }

        /** @return the number of facts for a rule */
        int count(Rule rule, EntryKind kind) {
            return record.entries().stream().filter(entry -> entry.rule() == rule && entry.kind() == kind).mapToInt(ConversionRecord.Entry::count).sum();
        }

        FileIndex file() {
            return index(record.file(), text());
        }

        String text() {
            return new String(bytes, StandardCharsets.UTF_8);
        }
    }

    static Result convert(FileIndex file, CgmesVersion target, FileIndex... dependencies) {
        return convert(Options.WORKING_DATA, file, target, Dependencies.of(dependencies));
    }

    static Result back(FileIndex file, CgmesVersion target, ConversionRecord record, FileIndex... dependencies) {
        return convert(Options.WORKING_DATA, file, target, Dependencies.of(dependencies).with(List.of(record)));
    }

    static Result convert(Options options, FileIndex file, CgmesVersion target, Dependencies dependencies) {
        var out = new ByteArrayOutputStream();
        try {
            return result(new CgmesConverter(options).convert(file, target, dependencies, out), out.toByteArray());
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    static Result result(ConversionRecord record, byte[] bytes) {
        var header = new TreeMap<String, List<String>>();
        return new Result(record, bytes, bytes.length == 0 ? Map.of() : read(bytes, header), header);
    }

    /** @return class and property names with the prefixes cim and eu, identifiers without "#_" */
    static Map<String, Map<String, List<String>>> read(byte[] bytes, Map<String, List<String>> header) {
        try {
            var factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            var root = factory.newDocumentBuilder().parse(new ByteArrayInputStream(bytes)).getDocumentElement();
            var result = new TreeMap<String, Map<String, List<String>>>();
            for (var element : children(root)) {
                var id = element.hasAttributeNS(RDF, "ID") ? element.getAttributeNS(RDF, "ID").substring(1) : element.getAttributeNS(RDF, "about");
                id = id.startsWith("#_") ? id.substring(2) : id.replace("urn:uuid:", "");
                boolean isHeader = element.getNamespaceURI().equals(MD);
                var properties = isHeader ? header : result.computeIfAbsent(id, key -> new TreeMap<>());
                properties.computeIfAbsent("type", key -> new ArrayList<>()).add(name(element.getNamespaceURI() + element.getLocalName()));
                if (isHeader) {
                    properties.put("id", new ArrayList<>(List.of(id)));
                }
                for (var property : children(element)) {
                    var resource = property.getAttributeNS(RDF, "resource");
                    var value = resource.isEmpty() ? property.getTextContent() : resource.startsWith("#_") ? resource.substring(2)
                            : resource.startsWith("urn:uuid:") ? resource.substring(9) : name(resource);
                    properties.computeIfAbsent(name(property.getNamespaceURI() + property.getLocalName()), key -> new ArrayList<>()).add(value);
                }
            }
            return result;
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static String name(String iri) {
        for (var version : CgmesVersion.values()) {
            if (iri.startsWith(version.cim)) {
                return "cim:" + iri.substring(version.cim.length());
            }
            if (iri.startsWith(version.european)) {
                return "eu:" + iri.substring(version.european.length());
            }
        }
        return iri.startsWith(MD) ? iri.substring(MD.length()) : iri;
    }

    private static List<Element> children(Element parent) {
        var result = new ArrayList<Element>();
        for (var node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element element) {
                result.add(element);
            }
        }
        return result;
    }
}
