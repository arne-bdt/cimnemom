package io.github.arnebdt.cimnemom.nmm.delivery;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/** Finds the short names of profiles without a schema, because an archive has none. */
// [impl->dsn~archive-headers~1]
final class ProfileNames {

    /** The names of a boundary and of common data in a header that names no profile. */
    private static final String BOUNDARY = "EQBD";
    private static final String COMMON = "CD";

    private final Map<String, List<String>> names;

    /** @param names for a short name: the names of the profile in its IRI */
    ProfileNames(Map<String, List<String>> names) {
        this.names = names;
    }

    /**
     * @param profiles the IRIs of the profiles in the header. An IRI with "#" at its end is only a vocabulary.
     * @param keywords the keywords of the header
     */
    List<String> of(List<String> profiles, List<String> keywords) {
        var found = profiles.stream().filter(iri -> !iri.endsWith("#")).map(this::shortName).filter(name -> !name.isEmpty()).distinct().sorted().toList();
        if (!found.isEmpty()) {
            return found;
        }
        return keywords.contains("BD") ? List.of(BOUNDARY) : keywords.contains(COMMON) ? List.of(COMMON)
                : keywords.stream().map(ProfileNames::clean).filter(name -> !name.isEmpty()).distinct().sorted().toList();
    }

    private String shortName(String iri) {
        var parts = iri.split("[/#]");
        for (var entry : names.entrySet()) {
            // CGMES 3.0 has a name such as CoreEquipment-EU.
            if (Stream.of(parts).anyMatch(part -> entry.getValue().stream().anyMatch(name -> part.equals(name) || part.startsWith(name + "-")))) {
                return entry.getKey();
            }
        }
        // For example, the last part with a letter in https://ap.cim4.eu/AvailabilitySchedule/2.3
        return Stream.of(parts).filter(part -> !part.isEmpty() && Character.isLetter(part.charAt(0))).reduce((one, next) -> next).map(ProfileNames::clean).orElse("");
    }

    /** A permission can contain only these characters. */
    private static String clean(String name) {
        return name.strip().replaceAll("[^A-Za-z0-9._-]", "_");
    }

    /** The name of the data for the permissions. A boundary and common data have the profile of the equipment, the same as in a dataset. */
    // [impl->dsn~archive-permissions~1]
    static String forPermission(String profile) {
        return profile.equals(COMMON) ? "EQ" : profile.length() > 2 && profile.endsWith("BD") ? profile.substring(0, profile.length() - 2) : profile;
    }
}
