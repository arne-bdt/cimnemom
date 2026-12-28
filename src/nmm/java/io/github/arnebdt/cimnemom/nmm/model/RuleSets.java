package io.github.arnebdt.cimnemom.nmm.model;

import com.fasterxml.jackson.annotation.JsonProperty;
import de.soptim.opencgmes.cimvocabcheck.core.prof.ShapesInfo;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.sparql.graph.GraphFactory;
import org.apache.jena.vocabulary.RDF;

/** The rule sets of a dataset, and also its quality gates. A user with the right RULES defines them, and they have versions, the same as the models. */
// [impl->dsn~rule-sets~3]
public record RuleSets(List<RuleSet> rules) {

    public static final Node GRAPH = NodeFactory.createURI("cgmes:rule-sets");
    private static final String START = "cgmes:rule-set:";
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9._-]+");
    /** The maximum for all rule sets together. The request for a validation contains the rules that are off, and it has the smallest limit for requests. */
    static final int MAX_SEVERITIES = 2000;
    static final int MAX_REASON = 200;
    private static final Node TYPE = WorkingData.property("RuleSet");
    private static final Node TITLE = WorkingData.property("title");
    private static final Node ALL = WorkingData.property("usesProfileDescriptions");
    private static final Node SHAPES = WorkingData.property("shapes");
    /** An older version of cimnemom wrote this property. */
    private static final Node DISABLED = WorkingData.property("disabledShape");
    private static final Node ONLY_NEW = WorkingData.property("ignoresOldResults");
    private static final Node SEVERITY = WorkingData.property("severity");
    private static final Node GATE = WorkingData.property("isQualityGate");
    private static final Node NEEDS = WorkingData.property("needsProfile");
    /** The type of an entry with the own severity of one rule. It refers to its rule set, thus two new entries are no conflict in a merge. */
    private static final Node ENTRY = WorkingData.property("OwnSeverity");
    private static final Node RULE_SET = WorkingData.property("ruleSet");
    private static final Node SHAPE = WorkingData.property("shape");
    private static final Node REASON = WorkingData.property("reason");
    private static final Node AUTHOR = WorkingData.property("author");
    private static final Node TIME = WorkingData.property("time");

    /** The action that starts a validation. */
    public enum Trigger {
        /** A change in a temporary branch, for example in an edit in the web interface. */
        EDIT,
        /** Each new commit on a branch. */
        COMMIT,
        /** A new branch. */
        BRANCH,
        /** A merge, for example "Save" in the web interface. */
        MERGE,
        /** The open projects together, in the grid of each target date. */
        PROJECT,
        /** A user or a program asks for the validation. This is always possible. */
        MANUAL;

        private Node property() {
            return WorkingData.property("on" + name().charAt(0) + name().substring(1).toLowerCase(Locale.ROOT));
        }
    }

    /** What the server does for an action. */
    public enum Mode { OFF, BACKGROUND, REQUIRED }

    /** The lowest severity that stops an action. */
    public enum Severity { VIOLATION, WARNING, INFO }

    /** The severity that a rule set gives to a rule. */
    // [impl->dsn~own-severities~1]
    public enum Level {
        VIOLATION, WARNING, INFO,
        /** The rule does not operate. */
        OFF;

        public static Level of(Severity severity) {
            return values()[severity.ordinal()];
        }

        /** Test if a result with this level stops an action, or if a quality gate is then not passed. */
        public boolean isAtLeast(Severity severity) {
            return ordinal() <= severity.ordinal();
        }
    }

    /**
     * The own severity of one rule.
     *
     * @param shape  the IRI of the node shape or the property shape
     * @param reason the reason of the user. It is null only for an entry from an older version.
     * @param author the user who made the entry. The service writes it, the same as the time.
     */
    // [impl->dsn~own-severities~1]
    public record OwnSeverity(String shape, Level severity, String reason, String author, Instant time) {

        private boolean isEqual(OwnSeverity other) {
            return shape.equals(other.shape) && severity == other.severity && Objects.equals(reason, other.reason);
        }
    }

    /**
     * One rule set, for example for a power flow calculation.
     *
     * @param profiles   if true, the set contains all shapes that apply to the profiles of the data
     * @param shapes     the names of more sets of shapes, without the start "cgmes:shapes:"
     * @param severities the own severities of single rules
     * @param disabled   the IRIs of shapes that the validation ignores, in the form of an older version. Only the request of a client can
     *                   contain them.
     * @param gate       true for a quality gate
     * @param needs      the profiles whose data must exist for the quality gate
     * @param onlyNew    if true, only results that the old data does not have stop an action
     */
    public record RuleSet(String name, String title, Boolean profiles, List<String> shapes, List<OwnSeverity> severities,
                   @JsonProperty(access = JsonProperty.Access.WRITE_ONLY) List<String> disabled, Boolean gate, List<String> needs, Mode edit, Mode commit, Mode branch,
                   Mode merge, Mode project, Boolean onlyNew, Severity severity) {

        public RuleSet {
            title = title == null ? "" : title;
            profiles = profiles != null && profiles;
            shapes = shapes == null ? List.of() : shapes.stream().distinct().sorted().toList();
            severities = severities == null ? List.of() : severities.stream().sorted(Comparator.comparing(item -> String.valueOf(item == null ? null : item.shape()))).toList();
            disabled = disabled == null ? List.of() : disabled.stream().distinct().sorted().toList();
            gate = gate != null && gate;
            needs = needs == null ? List.of() : needs.stream().distinct().sorted().toList();
            edit = Objects.requireNonNullElse(edit, Mode.OFF);
            commit = Objects.requireNonNullElse(commit, Mode.OFF);
            branch = Objects.requireNonNullElse(branch, Mode.OFF);
            merge = Objects.requireNonNullElse(merge, Mode.OFF);
            project = Objects.requireNonNullElse(project, Mode.OFF);
            onlyNew = onlyNew == null || onlyNew;
            severity = Objects.requireNonNullElse(severity, Severity.VIOLATION);
        }

        public Mode mode(Trigger trigger) {
            return switch (trigger) {
                case EDIT -> edit;
                case COMMIT -> commit;
                case BRANCH -> branch;
                case MERGE -> merge;
                case PROJECT -> project;
                case MANUAL -> Mode.OFF;
            };
        }

        /** The strongest mode of some actions that occur together, for example a merge and its commit. */
        public Mode mode(List<Trigger> triggers) {
            return triggers.stream().map(this::mode).max(Mode::compareTo).orElse(Mode.OFF);
        }

        public boolean contains(ShapesInfo set) {
            return profiles || shapes.contains(set.name());
        }

        /** The own severities, by the IRI of the rule. */
        public Map<String, Level> levels() {
            return severities.stream().collect(Collectors.toMap(OwnSeverity::shape, OwnSeverity::severity));
        }

        /** The rules that do not operate. */
        public List<String> off() {
            return severities.stream().filter(item -> item.severity() == Level.OFF).map(OwnSeverity::shape).toList();
        }

        /** Test if a validation with the other rule set gives the same results. A different severity needs no new validation. */
        public boolean hasSameInput(RuleSet other) {
            return profiles.equals(other.profiles) && shapes.equals(other.shapes) && off().equals(other.off());
        }

        private RuleSet with(List<OwnSeverity> entries) {
            return new RuleSet(name, title, profiles, shapes, entries, null, gate, needs, edit, commit, branch, merge, project, onlyNew, severity);
        }
    }

    /** Without a decision of an administrator, the server validates each commit and the open projects in the background with all shapes that apply. */
    static final RuleSets DEFAULT = new RuleSets(List.of(new RuleSet("profiles", "All shapes for the profiles of the data", true, null, null, null, false, null,
            Mode.OFF, Mode.BACKGROUND, Mode.OFF, Mode.OFF, Mode.BACKGROUND, true, Severity.VIOLATION)));

    public RuleSets {
        if (rules == null) {
            throw new VersionException(Code.INVALID, "The member rules is missing.");
        }
        var names = new HashSet<String>();
        for (var rule : rules) {
            if (rule.name() == null || !NAME.matcher(rule.name()).matches()) {
                throw new VersionException(Code.INVALID, "The name of a rule set can contain only letters, digits, '.', '_' and '-': " + rule.name());
            }
            if (!names.add(rule.name())) {
                throw new VersionException(Code.INVALID, "Two rule sets have the name " + rule.name() + ".");
            }
            if (rule.project() == Mode.REQUIRED) {
                throw new VersionException(Code.INVALID, "The member project can be OFF or BACKGROUND. Findings about projects never stop an action.");
            }
            for (var profile : rule.needs()) {
                if (!NAME.matcher(profile).matches()) {
                    throw new VersionException(Code.INVALID, "This is not the short name of a profile: " + profile);
                }
            }
            var shapes = new HashSet<String>();
            for (var entry : rule.severities()) {
                if (entry == null || entry.shape() == null || entry.severity() == null) {
                    throw new VersionException(Code.INVALID, "An entry of the member severities in the rule set " + rule.name() + " needs the members shape and severity.");
                }
                if (!shapes.add(entry.shape())) {
                    throw new VersionException(Code.INVALID, "The rule set " + rule.name() + " has two severities for the shape " + entry.shape() + ".");
                }
            }
            for (var iri : (Iterable<String>) Stream.concat(shapes.stream(), rule.disabled().stream())::iterator) {
                if (!iri.contains(":") || iri.matches("(?s).*[\\s<>\"{}|^`\\\\].*")) {
                    throw new VersionException(Code.INVALID, "This is not the IRI of a shape: " + iri);
                }
            }
        }
        rules = List.copyOf(rules);
    }

    /**
     * The rule sets for the database. An entry that is not new keeps its author and its time.
     *
     * @param old the present rule sets
     */
    // [impl->dsn~own-severities~1]
    public RuleSets signed(RuleSets old, String author, Instant time) {
        var result = new RuleSets(rules.stream().map(rule -> {
            var known = old.rules().stream().filter(item -> item.name().equals(rule.name())).flatMap(item -> item.severities().stream())
                    .collect(Collectors.toMap(OwnSeverity::shape, item -> item));
            var entries = new ArrayList<OwnSeverity>();
            for (var entry : rule.severities()) {
                var reason = entry.reason() == null || entry.reason().isBlank() ? null : entry.reason().strip();
                var next = new OwnSeverity(entry.shape(), entry.severity(), reason, author, time);
                var before = known.get(entry.shape());
                if (before != null && before.isEqual(next)) {
                    entries.add(before);
                    continue;
                }
                if (reason == null) {
                    throw new VersionException(Code.INVALID, "The own severity of the shape " + entry.shape() + " in the rule set " + rule.name() + " needs a reason.");
                }
                if (reason.length() > MAX_REASON) {
                    throw new VersionException(Code.INVALID, "The reason for the shape " + entry.shape() + " has more than " + MAX_REASON + " characters.");
                }
                entries.add(next);
            }
            for (var iri : rule.disabled()) {
                var other = entries.stream().filter(item -> item.shape().equals(iri)).findFirst().orElse(null);
                if (other == null) {
                    var before = known.get(iri);
                    entries.add(before != null && before.severity() == Level.OFF ? before : new OwnSeverity(iri, Level.OFF, null, author, time));
                } else if (other.severity() != Level.OFF) {
                    throw new VersionException(Code.INVALID, "The rule set " + rule.name() + " has two severities for the shape " + iri + ".");
                }
            }
            return rule.with(entries);
        }).toList());
        int count = result.rules().stream().mapToInt(rule -> rule.severities().size()).sum();
        if (count > MAX_SEVERITIES) {
            throw new VersionException(Code.INVALID, "The rule sets contain " + count + " own severities. The maximum is " + MAX_SEVERITIES + ".");
        }
        return result;
    }

    public RuleSet get(String name) {
        return rules.stream().filter(rule -> rule.name().equals(name)).findFirst()
                .orElseThrow(() -> new VersionException(Code.NOT_FOUND, "There is no rule set " + name + "."));
    }

    public static RuleSets of(Graph graph) {
        if (graph.isEmpty()) {
            return DEFAULT;
        }
        var entries = entries(graph);
        return new RuleSets(graph.find(Node.ANY, RDF.type.asNode(), TYPE).mapWith(t -> t.getSubject()).toList().stream()
                .sorted((a, b) -> a.toString().compareTo(b.toString())).map(node -> {
                    var modes = new EnumMap<Trigger, Mode>(Trigger.class);
                    for (var trigger : Trigger.values()) {
                        modes.put(trigger, value(Mode.class, graph, node, trigger.property()));
                    }
                    return new RuleSet(node.toString().replaceFirst("^" + START, ""), WorkingData.value(graph, node, TITLE),
                            "true".equals(WorkingData.value(graph, node, ALL)),
                            WorkingData.values(graph, node, SHAPES).stream().map(iri -> iri.replaceFirst("^" + ProfileCatalog.SHAPES, "")).toList(),
                            severities(graph, node, entries.getOrDefault(node, List.of())), null, "true".equals(WorkingData.value(graph, node, GATE)),
                            WorkingData.values(graph, node, NEEDS), modes.get(Trigger.EDIT), modes.get(Trigger.COMMIT), modes.get(Trigger.BRANCH),
                            modes.get(Trigger.MERGE), modes.get(Trigger.PROJECT), !"false".equals(WorkingData.value(graph, node, ONLY_NEW)), value(Severity.class, graph, node, SEVERITY));
                }).toList());
    }

    /** The own severities, by their rule sets. */
    private static Map<Node, List<OwnSeverity>> entries(Graph graph) {
        return graph.find(Node.ANY, RULE_SET, Node.ANY).toList().stream().collect(Collectors.groupingBy(t -> t.getObject(), Collectors.mapping(t -> {
            var entry = t.getSubject();
            var time = WorkingData.value(graph, entry, TIME);
            return new OwnSeverity(WorkingData.value(graph, entry, SHAPE), value(Level.class, graph, entry, SEVERITY), WorkingData.value(graph, entry, REASON),
                    WorkingData.value(graph, entry, AUTHOR), time == null ? null : Part.parseTime(time));
        }, Collectors.toList())));
    }

    /** Add the disabled shapes of an older version. */
    private static List<OwnSeverity> severities(Graph graph, Node rule, List<OwnSeverity> entries) {
        var known = entries.stream().map(OwnSeverity::shape).collect(Collectors.toSet());
        return Stream.concat(entries.stream(), WorkingData.values(graph, rule, DISABLED).stream().filter(iri -> !known.contains(iri))
                .map(iri -> new OwnSeverity(iri, Level.OFF, null, null, null))).toList();
    }

    private static String hash(String iri) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(iri.getBytes(StandardCharsets.UTF_8)), 0, 16);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static <E extends Enum<E>> E value(Class<E> type, Graph graph, Node subject, Node property) {
        var text = WorkingData.value(graph, subject, property);
        if (text == null) {
            return null;
        }
        return Arrays.stream(type.getEnumConstants()).filter(value -> value.name().equalsIgnoreCase(text)).findFirst()
                .orElseThrow(() -> new VersionException(Code.INVALID, "This value in the graph " + GRAPH + " is not correct: " + text + ". Use one of "
                        + Arrays.stream(type.getEnumConstants()).map(value -> value.name().toLowerCase(Locale.ROOT)).collect(Collectors.joining(", ")) + "."));
    }

    public Graph graph() {
        var graph = GraphFactory.createDefaultGraph();
        for (var rule : rules) {
            var node = NodeFactory.createURI(START + rule.name());
            graph.add(node, RDF.type.asNode(), TYPE);
            if (!rule.title().isEmpty()) {
                graph.add(node, TITLE, NodeFactory.createLiteralString(rule.title()));
            }
            graph.add(node, ALL, NodeFactory.createLiteralByValue(rule.profiles()));
            graph.add(node, ONLY_NEW, NodeFactory.createLiteralByValue(rule.onlyNew()));
            graph.add(node, SEVERITY, text(rule.severity()));
            rule.shapes().forEach(name -> graph.add(node, SHAPES, NodeFactory.createURI(ProfileCatalog.SHAPES + name)));
            graph.add(node, GATE, NodeFactory.createLiteralByValue(rule.gate()));
            rule.needs().forEach(profile -> graph.add(node, NEEDS, NodeFactory.createLiteralString(profile)));
            rule.severities().forEach(item -> add(graph, node, item));
            Map.of(Trigger.EDIT, rule.edit(), Trigger.COMMIT, rule.commit(), Trigger.BRANCH, rule.branch(), Trigger.MERGE, rule.merge(),
                            Trigger.PROJECT, rule.project())
                    .forEach((trigger, mode) -> graph.add(node, trigger.property(), text(mode)));
        }
        return graph;
    }

    private static void add(Graph graph, Node rule, OwnSeverity item) {
        var entry = NodeFactory.createURI(rule.getURI() + ":" + hash(item.shape()));
        graph.add(entry, RDF.type.asNode(), ENTRY);
        graph.add(entry, RULE_SET, rule);
        graph.add(entry, SHAPE, NodeFactory.createURI(item.shape()));
        graph.add(entry, SEVERITY, text(item.severity()));
        if (item.reason() != null) {
            graph.add(entry, REASON, NodeFactory.createLiteralString(item.reason()));
        }
        if (item.author() != null) {
            graph.add(entry, AUTHOR, NodeFactory.createLiteralString(item.author()));
        }
        if (item.time() != null) {
            graph.add(entry, TIME, NodeFactory.createLiteralDT(item.time().toString(), XSDDatatype.XSDdateTime));
        }
    }

    private static Node text(Enum<?> value) {
        return NodeFactory.createLiteralString(value.name().toLowerCase(Locale.ROOT));
    }
}
