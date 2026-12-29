package io.github.arnebdt.cimnemom.converter;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Writes one CIMXML file object by object. Equal input always gives equal bytes. */
// [impl->dsn~conversion-streams~1]
final class ModelWriter {
    private final Writer out;
    private final CgmesVersion version;
    private final Map<String, String> prefixes = new LinkedHashMap<>();

    /** @param others the prefixes of the namespaces that are not from CGMES */
    ModelWriter(OutputStream out, CgmesVersion version, Map<String, String> others) throws IOException {
        this.out = new BufferedWriter(new OutputStreamWriter(out, StandardCharsets.UTF_8), 1 << 16);
        this.version = version;
        var used = new HashSet<>(List.of("rdf", "cim", "eu", "md", "xml", ""));
        this.out.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<rdf:RDF xmlns:rdf=\"" + ModelReader.RDF + "\" xmlns:cim=\"" + version.cim
                + "\" xmlns:eu=\"" + version.european + "\" xmlns:md=\"" + ModelReader.MD + "\"");
        for (var entry : others.entrySet()) {
            var namespace = entry.getKey();
            if (namespace.equals(ModelReader.RDF) || namespace.equals(ModelReader.MD) || isCgmes(namespace)) {
                continue;
            }
            var prefix = entry.getValue();
            for (int i = 1; !used.add(prefix); i++) {
                prefix = "ns" + i;
            }
            prefixes.put(namespace, prefix);
            this.out.write(" xmlns:" + prefix + "=\"");
            escape(namespace, true);
            this.out.write('"');
        }
        this.out.write(">\n");
    }

    private static boolean isCgmes(String namespace) {
        for (var version : CgmesVersion.values()) {
            if (namespace.equals(version.cim) || namespace.equals(version.european)) {
                return true;
            }
        }
        return false;
    }

    void header(Header header) throws IOException {
        element("md:FullModel", "rdf:about", Identifiers.isIri(header.id()) ? header.id() : "urn:uuid:" + header.id(), header.properties(), true);
    }

    void object(ModelObject object) throws IOException {
        element(object.type, object.defined ? "rdf:ID" : "rdf:about",
                object.defined ? "_" + object.id : Identifiers.reference(object.id), object.properties, false);
    }

    private void element(String type, String attribute, String id, List<Property> properties, boolean header) throws IOException {
        var name = name(type);
        out.write("  <" + name + " " + attribute + "=\"");
        escape(id, true);
        out.write("\">\n");
        for (var property : properties) {
            var element = name(property.name());
            out.write("    <");
            out.write(element);
            if (property.kind() == Property.Kind.TEXT) {
                if (property.attribute() != null) {
                    int equals = property.attribute().indexOf('=');
                    out.write(" " + property.attribute().substring(0, equals) + "=\"");
                    escape(property.attribute().substring(equals + 1), true);
                    out.write('"');
                }
                out.write('>');
                escape(property.value(), false);
                out.write("</");
                out.write(element);
                out.write(">\n");
            } else if (property.kind() == Property.Kind.XML) {
                out.write('>');
                out.write(property.value());
                out.write("</");
                out.write(element);
                out.write(">\n");
            } else {
                out.write(" rdf:resource=\"");
                escape(resource(property, header), true);
                out.write("\"/>\n");
            }
        }
        out.write("  </" + name + ">\n");
    }

    private String resource(Property property, boolean header) {
        return switch (property.kind()) {
            case OBJECT -> header && !Identifiers.isIri(property.value()) ? "urn:uuid:" + property.value() : Identifiers.reference(property.value());
            case NAME -> property.value().startsWith("eu:") ? version.european + property.value().substring(3)
                    : version.cim + property.value().substring(4);
            default -> property.value();
        };
    }

    private String name(String name) {
        if (!name.startsWith("{")) {
            return name;
        }
        int end = name.indexOf('}');
        var prefix = prefixes.get(name.substring(1, end));
        if (prefix == null) {
            throw new IllegalStateException("no prefix for " + name);
        }
        return prefix + ":" + name.substring(end + 1);
    }

    private void escape(String text, boolean attribute) throws IOException {
        escape(out, text, attribute);
    }

    static void escape(Writer out, String text, boolean attribute) throws IOException {
        int start = 0;
        for (int i = 0; i < text.length(); i++) {
            var replacement = switch (text.charAt(i)) {
                case '&' -> "&amp;";
                case '<' -> "&lt;";
                case '>' -> "&gt;";
                case '\r' -> "&#13;";
                case '"' -> attribute ? "&quot;" : null;
                case '\n' -> attribute ? "&#10;" : null;
                case '\t' -> attribute ? "&#9;" : null;
                default -> null;
            };
            if (replacement != null) {
                out.write(text, start, i - start);
                out.write(replacement);
                start = i + 1;
            }
        }
        out.write(text, start, text.length() - start);
    }

    void end() throws IOException {
        out.write("</rdf:RDF>\n");
        out.flush();
    }
}
