package io.github.arnebdt.cimnemom.nmm;

import io.github.arnebdt.cimnemom.version.State;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;

/**
 * One part of a network model, for example "EQ" or "EQ:Belgovia". Each version of the part has the same graph names.
 *
 * <ul>
 *   <li>cgmes:model:EQ contains the objects.
 *   <li>cgmes:header:EQ contains the header of the model.
 *   <li>cgmes:schema:EQ contains the classes and properties of the profile.
 * </ul>
 */
// [impl->dsn~logical-graph-names~1]
record Part(String key) {

    static final String MODEL = "cgmes:model:";
    static final String HEADER = "cgmes:header:";
    static final String SCHEMA = "cgmes:schema:";

    /**
     * The short names of the profiles. The key is a part of the profile IRI of CGMES 3.0 or 2.4.15. One file can
     * contain more than one profile. Then the first name in this list applies.
     */
    private static final Map<String, String> PROFILES = new LinkedHashMap<>();

    static {
        PROFILES.put("CoreEquipment", "EQ");
        PROFILES.put("EquipmentCore", "EQ");
        PROFILES.put("EquipmentBoundary", "EQBD");
        PROFILES.put("Operation", "OP");
        PROFILES.put("EquipmentOperation", "OP");
        PROFILES.put("ShortCircuit", "SC");
        PROFILES.put("EquipmentShortCircuit", "SC");
        PROFILES.put("SteadyStateHypothesis", "SSH");
        PROFILES.put("TopologyBoundary", "TPBD");
        PROFILES.put("Topology", "TP");
        PROFILES.put("StateVariables", "SV");
        PROFILES.put("Dynamics", "DY");
        PROFILES.put("DiagramLayout", "DL");
        PROFILES.put("GeographicalLocation", "GL");
    }

    Node model() {
        return NodeFactory.createURI(MODEL + key);
    }

    Node header() {
        return NodeFactory.createURI(HEADER + key);
    }

    /** Find the part of a model graph or a header graph. */
    static Optional<Part> of(Node graph) {
        return Stream.of(MODEL, HEADER).filter(graph.toString()::startsWith)
                .map(start -> new Part(graph.toString().substring(start.length()))).findFirst();
    }

    /**
     * Calculate the part from the profiles in a header.
     *
     * @param grid the name of the grid if the dataset contains more than one grid, or null
     */
    static Part of(List<String> profiles, String grid) {
        if (profiles.isEmpty()) {
            throw new VersionException(Code.INVALID, "The model has no profile. The server cannot name its graph.");
        }
        if (grid != null && !grid.matches("[A-Za-z0-9._-]+")) {
            throw new VersionException(Code.INVALID, "The name of a grid can contain only letters, digits, '.', '_' and '-': " + grid);
        }
        var names = profiles.stream().map(Part::profileName).toList();
        var profile = PROFILES.entrySet().stream().filter(e -> names.contains(e.getKey())).map(Map.Entry::getValue).findFirst()
                .orElseGet(() -> names.stream().sorted().findFirst().orElseThrow());
        return new Part(grid == null ? profile : profile + ":" + grid);
    }

    /** The short name for the profile of a vocabulary. */
    static String shortName(String profile) {
        return of(List.of(profile), null).key();
    }

    /** Find the name in an IRI such as http://iec.ch/TC57/ns/CIM/CoreEquipment-EU/3.0. */
    private static String profileName(String iri) {
        var words = Stream.of(iri.split("[/#]")).filter(word -> word.matches("[A-Za-z][A-Za-z0-9_-]*")).toList();
        if (words.isEmpty()) {
            throw new VersionException(Code.INVALID, "This is not the IRI of a profile: " + iri);
        }
        return words.getLast().replaceFirst("-EU$", "");
    }

    /** All parts with a header, in the sequence of their names. */
    static List<Part> all(State state) {
        return state.graphNames().stream().map(Node::toString).filter(name -> name.startsWith(HEADER)).sorted()
                .map(name -> new Part(name.substring(HEADER.length()))).toList();
    }
}
