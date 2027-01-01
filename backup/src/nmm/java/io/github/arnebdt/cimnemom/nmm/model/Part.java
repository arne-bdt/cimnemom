package io.github.arnebdt.cimnemom.nmm.model;

import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;

/**
 * The key of working data: its purpose, its profile, its owner and its scenario time, for example
 * "EQ:belgovia.bo_CGMES:20220616T233000Z". All its versions have the same graph names.
 *
 * <ul>
 *   <li>cgmes:model:KEY contains the objects.
 *   <li>cgmes:model-info:KEY contains the {@link WorkingData information} about the data.
 *   <li>Boundaries and common data have the names cgmes:boundary:KEY and cgmes:common:KEY.
 * </ul>
 *
 * <p>In a {@link Context}, the graph cgmes:model:EQ shows all selected data with this profile, and cgmes:header:EQ shows the
 * headers of the exchanged models.
 *
 * @param owner a short form of the authority. The information contains the full form.
 * @param time  the start of the validity in UTC, or an empty text if the data has none
 */
// [impl->dsn~logical-graph-names~6]
public record Part(Kind kind, String profile, String owner, String time) {

    /** The purpose of a model. Models with different purposes can have the same profile. */
    public enum Kind {
        GRID("model"), BOUNDARY("boundary"), COMMON("common");

        private final String model;
        private final String header;
        private final String info;
        private final String file;

        Kind(String name) {
            model = "cgmes:" + name + ":";
            header = "cgmes:" + (name.equals("model") ? "" : name + "-") + "header:";
            info = "cgmes:" + name + "-info:";
            file = "cgmes:" + (name.equals("model") ? "" : name + "-") + "file:";
        }

        /** Read the parameter of a request. The result is null if the client does not give a value. */
        public static Kind parse(String text) {
            if (text == null) {
                return null;
            }
            return Stream.of(values()).filter(kind -> kind.name().toLowerCase(Locale.ROOT).equals(text)).findFirst()
                    .orElseThrow(() -> new VersionException(Code.INVALID, "The kind must be grid, boundary or common, and not " + text));
        }
    }

    /** The graph that tells how the service made a context. */
    public static final Node CONTEXT = NodeFactory.createURI("cgmes:context");
    /** The starts of the names of all graphs with information. */
    public static final List<String> INFOS = Stream.of(Kind.values()).map(kind -> kind.info).toList();
    /** The starts of the names that are different in a context. */
    public static final List<String> STARTS = Stream.of(Kind.values()).flatMap(kind -> Stream.of(kind.model, kind.header, kind.info)).toList();

    private static final String WORD = "[A-Za-z0-9._-]+";
    private static final Pattern KEY = Pattern.compile("(" + WORD + "):(" + WORD + ")(?::(" + WORD + "))?");
    private static final Pattern CONTEXT_NAME = Pattern.compile("(?:"
            + Stream.of(Kind.values()).flatMap(kind -> Stream.of(kind.model, kind.header)).collect(Collectors.joining("|")) + ")" + WORD);
    /** The profile that a boundary and common data use if their headers name no profile. */
    private static final String EQUIPMENT = "EQ";
    /** The end of the short name of a profile that is only for boundaries, for example EQBD. */
    private static final String ONLY_BOUNDARY = "BD";
    private static final DateTimeFormatter WITH_OFFSET = DateTimeFormatter.ISO_OFFSET_DATE_TIME;
    private static final DateTimeFormatter WITHOUT_OFFSET = DateTimeFormatter.ISO_LOCAL_DATE_TIME.withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter EXACT_TIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss.SSSSSSSSS'Z'").withZone(ZoneOffset.UTC);

    /**
     * What the client tells about a file, because the file does not always contain it.
     *
     * @param authority the authority of a file whose header contains none, or null
     * @param kind      the purpose of the file, or null if the header gives it
     * @param withoutTime tells for which data the dataset keeps no time. This comes from the dataset, and not from the client.
     */
    public record Target(String authority, Kind kind, Predicate<Part> withoutTime) {
        public static final Target DEFAULT = new Target(null, null);

        public Target(String authority, Kind kind) {
            this(authority, kind, part -> false);
        }

        public Target with(Kind other) {
            return new Target(authority, other, withoutTime);
        }

        public Target withoutTime(Predicate<Part> other) {
            return new Target(authority, kind, other);
        }

        /** Tell if the dataset keeps no time of this data. */
        // [impl->dsn~master-data-names~2]
        public boolean hasNoTime(Part part) {
            return withoutTime.test(part);
        }
    }

    public String key() {
        return profile + ":" + owner + (time.isEmpty() ? "" : ":" + time);
    }

    /** The same part at a different scenario time. */
    public Part at(Instant other) {
        return new Part(kind, profile, owner, time(other));
    }

    /** The same part in a dataset without times. */
    // [impl->dsn~master-data-names~2]
    public Part withoutTime() {
        return time.isEmpty() ? this : new Part(kind, profile, owner, "");
    }

    /** The key without the time. A context contains a maximum of one time for it. */
    public String series() {
        return kind + ":" + profile + ":" + owner;
    }

    public Node model() {
        return NodeFactory.createURI(kind.model + key());
    }

    public Node info() {
        return NodeFactory.createURI(kind.info + key());
    }

    /** The name of a graph with the header and the objects of one model, the same as in a file. */
    // [impl->dsn~file-view~1]
    public Node file() {
        return NodeFactory.createURI(kind.file + key());
    }

    /** The name of the graph in a context. */
    public Node modelInContext() {
        return NodeFactory.createURI(kind.model + profile);
    }

    public Node headerInContext() {
        return NodeFactory.createURI(kind.header + profile);
    }

    /** Find the key in the name of a stored graph. */
    public static Optional<Part> of(Node graph) {
        var name = graph.toString();
        for (var kind : Kind.values()) {
            for (var start : List.of(kind.model, kind.info)) {
                var key = KEY.matcher(name.startsWith(start) ? name.substring(start.length()) : "");
                if (key.matches()) {
                    return Optional.of(new Part(kind, key.group(1), key.group(2), key.group(3) == null ? "" : key.group(3)));
                }
            }
        }
        return Optional.empty();
    }

    /** Test if the name has a meaning only in a context, for example cgmes:model:EQ. */
    public static boolean isContextName(String graph) {
        return graph.equals(CONTEXT.getURI()) || CONTEXT_NAME.matcher(graph).matches();
    }

    /**
     * Calculate the key from a dcat:Dataset.
     *
     * @param conformsTo the specifications of the dataset. Some of them can be the namespaces of vocabularies.
     * @param keywords   the keywords. BD tells that the dataset is a boundary, and CD that it is common data.
     * @param authority  the IRI that is the same for all versions of the model
     */
    public static Part ofDataset(Schemas schemas, List<String> conformsTo, List<String> keywords, String authority, Instant time, Kind target) {
        var kind = target != null ? target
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
        return of(profile, kind, authority, time);
    }

    /** Calculate the key from the header of an md:FullModel. */
    public static Part of(Schemas schemas, List<String> profiles, String authority, Instant time, Kind target) {
        if (profiles.isEmpty()) {
            throw new VersionException(Code.INVALID, "The model has no profile. The server cannot name its graph.");
        }
        return of(schemas.find(profiles, true), target, authority, time);
    }

    /** Tell if all data of a profile is a boundary, for example EQBD. */
    public static boolean isOnlyForBoundaries(String profile) {
        return profile.length() > ONLY_BOUNDARY.length() && profile.endsWith(ONLY_BOUNDARY);
    }

    /** The name of the profile that contains only the boundaries of a different profile, for example EQBD. Not each CGMES version has it. */
    public static String onlyForBoundaries(String profile) {
        return profile + ONLY_BOUNDARY;
    }

    private static Part of(String profile, Kind kind, String authority, Instant time) {
        boolean onlyBoundary = isOnlyForBoundaries(profile);
        if (onlyBoundary) {
            profile = profile.substring(0, profile.length() - ONLY_BOUNDARY.length());
        }
        if (kind == null) {
            kind = onlyBoundary ? Kind.BOUNDARY : Kind.GRID;
        }
        return new Part(kind, profile, owner(authority), time(time));
    }

    /** The authority without the scheme of its IRI, for example belgovia.bo_CGMES. */
    public static String owner(String authority) {
        var name = authority == null ? "" : authority.strip().replaceFirst("^[A-Za-z][A-Za-z0-9+.-]*:/*", "");
        // A regular expression for the end needs quadratic time for a long text of these characters.
        int end = name.length();
        while (end > 0 && "/#:".indexOf(name.charAt(end - 1)) >= 0) {
            end--;
        }
        name = name.substring(0, end).replaceAll("[^A-Za-z0-9._-]", "_");
        if (name.isEmpty()) {
            throw new VersionException(Code.INVALID, "The header of the model does not tell its authority. Use the parameter mas.");
        }
        return name;
    }

    /** A time in the form for names, or an empty text. */
    public static String time(Instant time) {
        return time == null ? "" : (time.equals(time.truncatedTo(ChronoUnit.SECONDS)) ? TIME : EXACT_TIME).format(time);
    }

    /** Read a time of a header or a parameter. A time without an offset is in UTC. */
    public static Instant parseTime(String text) {
        for (var format : List.of(WITH_OFFSET, WITHOUT_OFFSET)) {
            try {
                return format.parse(text.strip(), Instant::from);
            } catch (DateTimeParseException e) {
                // Try the other form.
            }
        }
        throw new VersionException(Code.INVALID, "This is not a time, for example 2026-12-24T08:30:00Z: " + text);
    }
}
