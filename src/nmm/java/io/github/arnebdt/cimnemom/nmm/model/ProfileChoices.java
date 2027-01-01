package io.github.arnebdt.cimnemom.nmm.model;

import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.State;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Predicate;
import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.sparql.graph.GraphFactory;

/**
 * What the administrators decided about the profiles of a dataset. It is in a graph of the dataset, thus each version has its own. The program never
 * decides: a profile without an entry is not decided.
 *
 * @param zone     the time zone for the length of a day
 * @param profiles the decisions, by the short names of the profiles
 */
// [impl->dsn~profile-choices~1]
public record ProfileChoices(ZoneId zone, Map<String, Choice> profiles) {

    /**
     * The decision about one profile.
     *
     * @param inMasterData true if master data can contain the profile. A study has no use for it, thus it can be null there.
     * @param appliesTo    what one file applies to in a study
     */
    public record Choice(Boolean inMasterData, AppliesTo appliesTo) {

        private static final String IN_MASTER_DATA = "in-master-data";
        private static final String ONLY_IN_STUDIES = "only-in-studies";

        /** Read a setting, for example "in-master-data,whole-study". */
        static Choice of(String text) {
            var parts = List.of(text.strip().split("\\s*,\\s*"));
            if (parts.size() != 2 || !List.of(IN_MASTER_DATA, ONLY_IN_STUDIES).contains(parts.getFirst())) {
                throw new VersionException(Code.INVALID, "Use " + IN_MASTER_DATA + " or " + ONLY_IN_STUDIES + ", then a comma, and then what one file applies to in a study.");
            }
            return new Choice(parts.getFirst().equals(IN_MASTER_DATA), AppliesTo.of(parts.getLast()));
        }
    }

    public static final Node GRAPH = NodeFactory.createURI("cgmes:profile-choices");
    public static final ProfileChoices NONE = new ProfileChoices(ZoneOffset.UTC, Map.of());
    private static final Node ZONE = WorkingData.property("timeZone");
    private static final Node IN_MASTER_DATA = WorkingData.property("inMasterData");
    private static final Node APPLIES_TO = WorkingData.property("appliesTo");

    /**
     * Read the setting with the choices for new profiles.
     *
     * @param setting the name of the setting, for the message about a wrong value
     */
    public static Map<String, Choice> usual(String setting, Map<String, String> values) {
        // The name of an environment variable does not keep the case of the profile. The first value has the highest priority.
        var result = new TreeMap<String, Choice>(String.CASE_INSENSITIVE_ORDER);
        values.forEach((profile, text) -> {
            try {
                result.putIfAbsent(profile, Choice.of(text));
            } catch (VersionException e) {
                throw new IllegalArgumentException("The setting " + setting + "." + profile + " has the value \"" + text + "\". " + e.getMessage(), e);
            }
        });
        return result;
    }

    /** @param zone the name of a time zone, or null for UTC */
    public static ZoneId zone(String zone) {
        try {
            return zone == null || zone.equals("UTC") ? ZoneOffset.UTC : ZoneId.of(zone);
        } catch (DateTimeException e) {
            throw new VersionException(Code.INVALID, "This is not a time zone, for example Europe/Brussels: " + zone);
        }
    }

    /** Read the graph. Incorrect statements have no effect. An error here would make the complete branch unusable, and nobody could replace them. */
    public static ProfileChoices of(Graph graph) {
        var profiles = new TreeMap<String, Choice>();
        graph.find(Node.ANY, APPLIES_TO, Node.ANY).forEach(t -> AppliesTo.find(WorkingData.text(t.getObject())).ifPresent(appliesTo -> {
            var inMasterData = WorkingData.value(graph, t.getSubject(), IN_MASTER_DATA);
            profiles.put(t.getSubject().toString().replaceFirst("^" + Schemas.START, ""), new Choice(inMasterData == null ? null : inMasterData.equals("true"), appliesTo));
        }));
        try {
            return new ProfileChoices(zone(WorkingData.value(graph, GRAPH, ZONE)), profiles);
        } catch (VersionException e) {
            return new ProfileChoices(ZoneOffset.UTC, profiles);
        }
    }

    /**
     * The choices after a change.
     *
     * @throws VersionException if the change, for example SPARQL Update, writes something that {@link #of(Graph)} cannot read
     */
    public static ProfileChoices after(State state, Changes changes) {
        var change = changes.graphs().get(GRAPH);
        if (change == null) {
            return of(state.graph(GRAPH));
        }
        var graph = GraphFactory.createDefaultGraph();
        state.graph(GRAPH).find().filterDrop(change.deletions()::contains).forEach(graph::add);
        change.additions().forEach(graph::add);
        zone(WorkingData.value(graph, GRAPH, ZONE));
        graph.find(Node.ANY, APPLIES_TO, Node.ANY).forEach(t -> AppliesTo.of(WorkingData.text(t.getObject())));
        var result = of(graph);
        if (!graph.isIsomorphicWith(result.graph())) {
            throw new VersionException(Code.INVALID, "The graph " + GRAPH + " can contain one time zone and, for each profile, one value of appliesTo and one value of inMasterData (true or false)."
                    + " Delete the old values in the same change.");
        }
        return result;
    }

    /**
     * Add the new profiles of a dataset with the choices of the operator. All other new profiles have no decision.
     *
     * @param usual the choices from the settings
     */
    public ProfileChoices with(Schemas schemas, Map<String, Choice> usual) {
        var result = new TreeMap<>(profiles);
        schemas.list().stream().filter(info -> !info.isHeader()).forEach(info -> {
            var choice = usual.get(info.name());
            if (info.isIndependent()) {
                result.putIfAbsent(info.name(), new Choice(choice == null ? null : choice.inMasterData(), AppliesTo.WHOLE_STUDY));
            } else if (choice != null) {
                result.putIfAbsent(info.name(), choice);
            }
        });
        return new ProfileChoices(zone, result);
    }

    public Graph graph() {
        var graph = GraphFactory.createDefaultGraph();
        if (!zone.equals(ZoneOffset.UTC)) {
            graph.add(GRAPH, ZONE, NodeFactory.createLiteralString(zone.getId()));
        }
        profiles.forEach((profile, choice) -> {
            var subject = NodeFactory.createURI(Schemas.START + profile);
            graph.add(subject, APPLIES_TO, NodeFactory.createLiteralString(choice.appliesTo().toString()));
            if (choice.inMasterData() != null) {
                graph.add(subject, IN_MASTER_DATA, NodeFactory.createLiteralDT(choice.inMasterData().toString(), XSDDatatype.XSDboolean));
            }
        });
        return graph;
    }

    /**
     * The profile whose choice applies to some data. The names of the graphs do not contain the end of a profile that is only for boundaries, for example EQBD.
     *
     * @param isKnown tells if the dataset has the schema of a profile
     */
    // [impl->dsn~master-data-rule~3]
    public static String deciding(Part.Kind kind, String profile, Predicate<String> isKnown) {
        var own = Part.onlyForBoundaries(profile);
        return kind == Part.Kind.BOUNDARY && isKnown.test(own) ? own : profile;
    }

    /** @return true or false, or null if nobody decided */
    public Boolean inMasterData(String profile) {
        var choice = profiles.get(profile);
        return choice == null ? null : choice.inMasterData();
    }

    /** @return null if nobody decided. The data then applies exactly to its time. */
    public AppliesTo appliesTo(String profile) {
        var choice = profiles.get(profile);
        return choice == null ? null : choice.appliesTo();
    }
}
