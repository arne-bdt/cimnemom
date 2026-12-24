package io.github.arnebdt.cimnemom.nmm;

import io.github.arnebdt.cimnemom.version.State;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;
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
 *   <li>cgmes:boundary:EQ:North and cgmes:boundary-header:EQ:North contain one boundary. The store shows all boundaries
 *       together as cgmes:boundary:EQ.
 *   <li>cgmes:common:EQ and cgmes:common-header:EQ contain the common data of all grids.
 * </ul>
 */
// [impl->dsn~logical-graph-names~5]
record Part(String key, Kind kind) {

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

    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9._-]+");

    /** The starts of the names of all graphs with headers. */
    static final List<String> HEADERS = Stream.of(Kind.values()).map(kind -> kind.header).toList();

    /** The profile that a boundary and common data use if their headers name no profile. */
    private static final String EQUIPMENT = "EQ";
    /** The end of the short name of a profile that is only for boundaries, for example EQBD. */
    private static final String ONLY_BOUNDARY = "BD";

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

    /** The short name of the profile. */
    String profile() {
        return key.replaceFirst(":.*", "");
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
     * @param identity   the IRI that is the same for all versions of the model
     */
    static Part ofDataset(Schemas schemas, List<String> conformsTo, List<String> keywords, List<String> identity, Target target) {
        var kind = target.kind() != null ? target.kind()
                : keywords.contains("BD") ? Kind.BOUNDARY : keywords.contains("CD") ? Kind.COMMON : null;
        var profiles = conformsTo.stream().filter(iri -> !iri.endsWith("#")).toList();
        String profile;
        if (!profiles.isEmpty()) {
            profile = schemas.find(profiles, false);
        } else if (kind != null && kind != Kind.GRID && schemas.contains(EQUIPMENT)) {
            // The datasets of boundaries refer only to vocabularies. Their profile is always Core Equipment.
            profile = EQUIPMENT;
        } else {
            profile = keywords.stream().filter(schemas::contains).sorted().findFirst()
                    .orElseThrow(() -> schemas.missing("a dataset without a profile and with the keywords " + keywords));
        }
        return of(profile, kind, identity, target.grid());
    }

    /** Calculate the part from the profiles in the header of an md:FullModel. */
    static Part of(Schemas schemas, List<String> profiles, List<String> identity, Target target) {
        if (profiles.isEmpty()) {
            throw new VersionException(Code.INVALID, "The model has no profile. The server cannot name its graph.");
        }
        return of(schemas.find(profiles, true), target.kind(), identity, target.grid());
    }

    private static Part of(String profile, Kind kind, List<String> identity, String grid) {
        if (grid != null && !NAME.matcher(grid).matches()) {
            throw new VersionException(Code.INVALID, "The name of a grid can contain only letters, digits, '.', '_' and '-': " + grid);
        }
        boolean onlyBoundary = profile.length() > ONLY_BOUNDARY.length() && profile.endsWith(ONLY_BOUNDARY);
        if (onlyBoundary) {
            profile = profile.substring(0, profile.length() - ONLY_BOUNDARY.length());
        }
        if (kind == null) {
            kind = onlyBoundary ? Kind.BOUNDARY : Kind.GRID;
        }
        if (grid == null && kind == Kind.BOUNDARY) {
            grid = borderName(identity);
        }
        return new Part(grid == null ? profile : profile + ":" + grid, kind);
    }

    /** Each boundary has its own graphs, and the store shows them as one graph. Thus the client does not need to know this name. */
    private static String borderName(List<String> identity) {
        return identity.stream().map(iri -> iri.replaceFirst("[/#:]+$", "").replaceFirst("^.*[/#:]", "").replaceAll("[^A-Za-z0-9._-]", "_"))
                .filter(name -> !name.isEmpty()).findFirst()
                .orElseThrow(() -> new VersionException(Code.INVALID,
                        "The header of the boundary does not tell its authority. Use the parameter grid to give the boundary a name."));
    }

    /** All parts with a header, in the sequence of their names. */
    static List<Part> all(State state) {
        return state.graphNames().stream().map(Node::toString).filter(name -> HEADERS.stream().anyMatch(name::startsWith)).sorted()
                .map(name -> of(NodeFactory.createURI(name)).orElseThrow()).toList();
    }
}
