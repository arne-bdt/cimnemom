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
 *   <li>cgmes:boundary:EQ and cgmes:boundary-header:EQ contain a boundary. Its profile can be the same as for a grid.
 * </ul>
 */
// [impl->dsn~logical-graph-names~2]
record Part(String key, boolean boundary) {

    static final String MODEL = "cgmes:model:";
    static final String HEADER = "cgmes:header:";
    static final String BOUNDARY = "cgmes:boundary:";
    static final String BOUNDARY_HEADER = "cgmes:boundary-header:";
    static final String SCHEMA = "cgmes:schema:";

    /** The starts of the names of all graphs with headers. */
    static final List<String> HEADERS = List.of(HEADER, BOUNDARY_HEADER);

    /** The profiles that are only for boundaries, and the profiles with the same content for a grid. */
    private static final Map<String, String> BOUNDARIES = Map.of("EQBD", "EQ", "TPBD", "TP");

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

    /**
     * What the client tells about a file, because the file does not always contain it.
     *
     * @param grid     the name of the grid or of the border if the dataset contains more than one, or null
     * @param boundary true if the file is a boundary
     */
    record Target(String grid, boolean boundary) {
        static final Target DEFAULT = new Target(null, false);
    }

    /** The part of a grid. */
    Part(String key) {
        this(key, false);
    }

    Node model() {
        return NodeFactory.createURI((boundary ? BOUNDARY : MODEL) + key);
    }

    Node header() {
        return NodeFactory.createURI((boundary ? BOUNDARY_HEADER : HEADER) + key);
    }

    /** Find the part of a model graph or a header graph. */
    static Optional<Part> of(Node graph) {
        return Stream.of(MODEL, HEADER, BOUNDARY, BOUNDARY_HEADER).filter(graph.toString()::startsWith)
                .map(start -> new Part(graph.toString().substring(start.length()), start.startsWith("cgmes:boundary"))).findFirst();
    }

    /** Calculate the part from the profiles in a header. */
    static Part of(List<String> profiles, Target target) {
        var grid = target.grid();
        if (grid != null && !grid.matches("[A-Za-z0-9._-]+")) {
            throw new VersionException(Code.INVALID, "The name of a grid can contain only letters, digits, '.', '_' and '-': " + grid);
        }
        var profile = shortName(profiles);
        boolean boundary = target.boundary() || BOUNDARIES.containsKey(profile);
        profile = BOUNDARIES.getOrDefault(profile, profile);
        return new Part(grid == null ? profile : profile + ":" + grid, boundary);
    }

    /** The short name for the profiles of a header or a vocabulary. */
    static String shortName(List<String> profiles) {
        if (profiles.isEmpty()) {
            throw new VersionException(Code.INVALID, "The model has no profile. The server cannot name its graph.");
        }
        var names = profiles.stream().map(Part::profileName).toList();
        return PROFILES.entrySet().stream().filter(e -> names.contains(e.getKey())).map(Map.Entry::getValue).findFirst()
                .orElseGet(() -> names.stream().sorted().findFirst().orElseThrow());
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
        return state.graphNames().stream().map(Node::toString).filter(name -> HEADERS.stream().anyMatch(name::startsWith)).sorted()
                .map(name -> of(NodeFactory.createURI(name)).orElseThrow()).toList();
    }
}
