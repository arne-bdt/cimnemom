package io.github.arnebdt.cimnemom.converter;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The kinds of files that the converter knows, and the IRIs of their profiles (rules H4 to H9). */
public enum ModelKind {
    EQ, SSH, TP, EQBD, TPBD, SV, DL, GL;

    /** One IRI of a profile. The part tells the difference between the three profiles of EQ. */
    record Profile(CgmesVersion version, ModelKind kind, String part) {
    }

    private static final String OLD = "http://entsoe.eu/CIM/";
    private static final String NEW = "http://iec.ch/TC57/ns/CIM/";
    static final Map<String, Profile> PROFILES = Map.ofEntries(
            old("EquipmentCore/3/1", EQ, "EQ"), old("EquipmentOperation/3/1", EQ, "OP"), old("EquipmentShortCircuit/3/1", EQ, "SC"),
            old("SteadyStateHypothesis/1/1", SSH, "SSH"), old("Topology/4/1", TP, "TP"),
            old("EquipmentBoundary/3/1", EQBD, "EQBD"), old("EquipmentBoundaryOperation/3/1", EQBD, "EQBDOP"),
            old("TopologyBoundary/3/1", TPBD, "TPBD"), old("StateVariables/4/1", SV, "SV"),
            old("DiagramLayout/3/1", DL, "DL"), old("GeographicalLocation/2/1", GL, "GL"),
            next("CoreEquipment-EU/3.0", EQ, "EQ"), next("Operation-EU/3.0", EQ, "OP"), next("ShortCircuit-EU/3.0", EQ, "SC"),
            next("SteadyStateHypothesis-EU/3.0", SSH, "SSH"), next("Topology-EU/3.0", TP, "TP"),
            next("EquipmentBoundary-EU/3.0", EQBD, "EQBD"), next("StateVariables-EU/3.0", SV, "SV"),
            next("DiagramLayout-EU/3.0", DL, "DL"), next("GeographicalLocation-EU/3.0", GL, "GL"));
    /** Files with these profiles are correct, but the converter has no rules for them yet. */
    static final List<String> UNSUPPORTED = List.of(OLD + "Dynamics/", NEW + "Dynamics-EU/");

    private static Map.Entry<String, Profile> old(String name, ModelKind kind, String part) {
        return Map.entry(OLD + name, new Profile(CgmesVersion.V2_4_15, kind, part));
    }

    private static Map.Entry<String, Profile> next(String name, ModelKind kind, String part) {
        return Map.entry(NEW + name, new Profile(CgmesVersion.V3_0, kind, part));
    }

    /** @return true for the files that only refer to the grid. They are not a part of EQ, SSH, TP or the boundary */
    boolean isAddition() {
        return this == SV || isPicture();
    }

    /** @return true for the files about places. They belong to EQ, and not to one hour */
    boolean isPicture() {
        return this == DL || this == GL;
    }

    static String iri(CgmesVersion version, String part) {
        for (var entry : PROFILES.entrySet()) {
            if (entry.getValue().version() == version && entry.getValue().part().equals(part)) {
                return entry.getKey();
            }
        }
        throw new IllegalArgumentException(part);
    }

    /** @return the profiles in the header of a file. All of them have one version and one kind */
    static Set<Profile> of(Header header, String file) {
        var profiles = new LinkedHashSet<Profile>();
        for (var text : header.values(Header.PROFILE)) {
            var iri = text.strip();
            if (UNSUPPORTED.stream().anyMatch(iri::startsWith)) {
                throw new ConversionException(Rule.H8, file, "the converter has no rules for the profile " + iri);
            }
            var profile = PROFILES.get(iri);
            if (profile == null) {
                throw new ConversionException(Rule.H9, file, "unknown profile " + iri);
            }
            profiles.add(profile);
        }
        if (profiles.isEmpty()) {
            throw new ConversionException(Rule.H9, file, "the header contains no profile");
        }
        if (profiles.stream().map(Profile::kind).distinct().count() > 1 || profiles.stream().map(Profile::version).distinct().count() > 1) {
            throw new ConversionException(Rule.H9, file, "the header contains profiles that cannot be in one file: "
                    + String.join(", ", header.values(Header.PROFILE)));
        }
        return profiles;
    }
}
