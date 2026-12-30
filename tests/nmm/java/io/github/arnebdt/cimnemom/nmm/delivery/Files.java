package io.github.arnebdt.cimnemom.nmm.delivery;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Makes small CIMXML files with the headers that the tests need. */
public final class Files {

    static final Map<String, String> PROFILES = Map.of("EQ", "http://entsoe.eu/CIM/EquipmentCore/3/1", "SSH", "http://entsoe.eu/CIM/SteadyStateHypothesis/1/1",
            "TP", "http://iec.ch/TC57/ns/CIM/Topology-EU/3.0", "EQBD", "http://entsoe.eu/CIM/EquipmentBoundary/3/1");

    private Files() {
    }

    private static String document(String content) {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#" xmlns:cim="http://iec.ch/TC57/2013/CIM-schema-cim16#"
                  xmlns:md="http://iec.ch/TC57/61970-552/ModelDescription/1#" xmlns:dm="http://iec.ch/TC57/61970-552/DifferenceModel/1#">
                %s
                </rdf:RDF>
                """.formatted(content);
    }

    private static String property(String name, String value) {
        return value == null ? "" : "<md:Model." + name + ">" + value + "</md:Model." + name + ">\n";
    }

    private static String links(String name, String... models) {
        return Stream.of(models).map(model -> "<md:Model." + name + " rdf:resource=\"urn:uuid:" + model + "\"/>\n").collect(Collectors.joining());
    }

    /**
     * @param profile the short name, or null
     * @param time    the scenario time, or null
     * @param needs   the models that this model depends on
     */
    public static String full(String id, String authority, String profile, String time, String created, String data, String... needs) {
        return document("<md:FullModel rdf:about=\"urn:uuid:" + id + "\">\n" + property("modelingAuthoritySet", authority) + property("profile", profile == null ? null : PROFILES.get(profile))
                + property("scenarioTime", time) + property("created", created) + property("version", "1") + links("DependentOn", needs) + "</md:FullModel>\n"
                + "<cim:Load rdf:ID=\"_1\"><cim:Load.p>" + data + "</cim:Load.p></cim:Load>");
    }

    /** A difference model that names only its base, or with some more properties. */
    public static String difference(String id, String base, String created, String more) {
        return document("<dm:DifferenceModel rdf:about=\"urn:uuid:" + id + "\">\n" + property("created", created) + "<dm:reverseDifferences rdf:parseType=\"Statements\"/>\n"
                + "<dm:forwardDifferences rdf:parseType=\"Statements\"><cim:Load rdf:about=\"#_1\"><cim:Load.p>5</cim:Load.p></cim:Load></dm:forwardDifferences>\n"
                + links("Supersedes", base == null ? new String[0] : new String[]{base}) + more + "</dm:DifferenceModel>");
    }

    static String more(String authority, String profile, String time, String... needs) {
        return property("modelingAuthoritySet", authority) + property("profile", PROFILES.get(profile)) + property("scenarioTime", time) + links("DependentOn", needs);
    }

    static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
