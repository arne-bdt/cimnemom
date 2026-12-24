package io.github.arnebdt.cimnemom.nmm;

import io.github.arnebdt.cimnemom.version.State;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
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
 *   <li>cgmes:boundary:EQ and cgmes:boundary-header:EQ contain a boundary.
 *   <li>cgmes:common:EQ and cgmes:common-header:EQ contain the common data of all grids.
 * </ul>
 */
// [impl->dsn~logical-graph-names~4]
record Part(String key, Kind kind) {

    static final String SCHEMA = "cgmes:schema:";

    /** The purpose of a model. Models with different purposes can have the same profile. */
    enum Kind {
        GRID("cgmes:model:", "cgmes:header:"),
        BOUNDARY("cgmes:boundary:", "cgmes:boundary-header:"),
        COMMON("cgmes:common:", "cgmes:common-header:");

        private final String model;
        private final String header;

        Kind(String model, String header) {
            this.model = model;
            this.header = header;
        }

        /** Read the parameter of a request. The result is null if the client does not give a value. */
        static Kind parse(String text) {
            if (text == null) {
                return null;
            }
            return Stream.of(values()).filter(kind -> kind.name().toLowerCase(Locale.ROOT).equals(text)).findFirst()
                    .orElseThrow(() -> new VersionException(Code.INVALID, "The kind must be grid, boundary or common, and not " + text));
        }
    }

    /** The starts of the names of all graphs with headers. */
    static final List<String> HEADERS = Stream.of(Kind.values()).map(kind -> kind.header).toList();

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
        // The profiles for the network codes.
        PROFILES.put("AssessedElement", "AE");
        PROFILES.put("AvailabilitySchedule", "AS");
        PROFILES.put("Contingency", "CO");
        PROFILES.put("DatasetMetadata", "DM");
        PROFILES.put("EquipmentReliability", "ER");
        PROFILES.put("GridDisturbance", "GD");
        PROFILES.put("ImpactAssessmentMatrix", "IAM");
        PROFILES.put("MonitoringArea", "MA");
        PROFILES.put("ObjectRegistry", "OR");
        PROFILES.put("PowerSchedule", "PS");
        PROFILES.put("PowerSystemProject", "PSP");
        PROFILES.put("RemedialAction", "RA");
        PROFILES.put("RemedialActionSchedule", "RAS");
        PROFILES.put("SecurityAnalysisResult", "SAR");
        PROFILES.put("SensitivityMatrix", "SM");
        PROFILES.put("StateInstructionSchedule", "SIS");
        PROFILES.put("SteadyStateHypothesisSchedule", "SHS");
        PROFILES.put("SteadyStateInstruction", "SSI");
    }

    /**
     * What the client tells about a file, because the file does not always contain it.
     *
     * @param grid the name of the grid or of the border if the dataset contains more than one, or null
     * @param kind the purpose of the file, or null if the profile gives it
     */
    record Target(String grid, Kind kind) {
        static final Target DEFAULT = new Target(null, null);
    }

    /** The part of a grid. */
    Part(String key) {
        this(key, Kind.GRID);
    }

    Node model() {
        return NodeFactory.createURI(kind.model + key);
    }

    Node header() {
        return NodeFactory.createURI(kind.header + key);
    }

    /** Find the part of a model graph or a header graph. */
    static Optional<Part> of(Node graph) {
        var name = graph.toString();
        return Stream.of(Kind.values()).flatMap(kind -> Stream.of(kind.model, kind.header).filter(name::startsWith)
                .map(start -> new Part(name.substring(start.length()), kind))).findFirst();
    }

    /**
     * Calculate the part from a dcat:Dataset.
     *
     * @param conformsTo the specifications of the dataset. Some of them can be the namespaces of vocabularies.
     * @param keywords   the keywords. BD tells that the dataset is a boundary, and CD that it is common data.
     */
    static Part ofDataset(List<String> conformsTo, List<String> keywords, Target target) {
        var kind = target.kind() != null ? target.kind()
                : keywords.contains("BD") ? Kind.BOUNDARY : keywords.contains("CD") ? Kind.COMMON : null;
        var profiles = conformsTo.stream().filter(iri -> !iri.endsWith("#")).toList();
        boolean known = profiles.stream().map(Part::profileName).anyMatch(PROFILES::containsKey);
        if (!known && kind != null && kind != Kind.GRID) {
            // The datasets of boundaries refer only to vocabularies. Their profile is always Core Equipment.
            profiles = List.of("CoreEquipment");
        } else if (!known && keywords.isEmpty()) {
            throw new VersionException(Code.INVALID, "The dataset has no known profile and no keyword. It is not a part of a network model.");
        }
        return of(profiles, new Target(target.grid(), kind));
    }

    /** Calculate the part from the profiles in a header. */
    static Part of(List<String> profiles, Target target) {
        var grid = target.grid();
        if (grid != null && !grid.matches("[A-Za-z0-9._-]+")) {
            throw new VersionException(Code.INVALID, "The name of a grid can contain only letters, digits, '.', '_' and '-': " + grid);
        }
        var profile = shortName(profiles);
        var kind = target.kind() != null ? target.kind() : BOUNDARIES.containsKey(profile) ? Kind.BOUNDARY : Kind.GRID;
        profile = BOUNDARIES.getOrDefault(profile, profile);
        return new Part(grid == null ? profile : profile + ":" + grid, kind);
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
