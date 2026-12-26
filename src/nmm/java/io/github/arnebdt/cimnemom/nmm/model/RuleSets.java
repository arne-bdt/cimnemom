package io.github.arnebdt.cimnemom.nmm.model;

import de.soptim.opencgmes.cimvocabcheck.core.prof.ShapesInfo;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.sparql.graph.GraphFactory;
import org.apache.jena.vocabulary.RDF;

/** The rule sets of a dataset. An administrator defines them, and they have versions, the same as the models. */
// [impl->dsn~rule-sets~2]
public record RuleSets(List<RuleSet> rules) {

    public static final Node GRAPH = NodeFactory.createURI("cgmes:rule-sets");
    private static final String START = "cgmes:rule-set:";
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9._-]+");
    private static final Node TYPE = WorkingData.property("RuleSet");
    private static final Node TITLE = WorkingData.property("title");
    private static final Node ALL = WorkingData.property("usesProfileDescriptions");
    private static final Node SHAPES = WorkingData.property("shapes");
    private static final Node DISABLED = WorkingData.property("disabledShape");
    private static final Node ONLY_NEW = WorkingData.property("ignoresOldResults");
    private static final Node SEVERITY = WorkingData.property("severity");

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

    /**
     * One rule set, for example for a power flow calculation.
     *
     * @param profiles if true, the set contains all shapes that apply to the profiles of the data
     * @param shapes   the names of more sets of shapes, without the start "cgmes:shapes:"
     * @param disabled the IRIs of shapes that the validation ignores
     * @param onlyNew  if true, only results that the old data does not have stop an action
     */
    public record RuleSet(String name, String title, Boolean profiles, List<String> shapes, List<String> disabled, Mode edit, Mode commit, Mode branch, Mode merge,
                   Mode project, Boolean onlyNew, Severity severity) {

        public RuleSet {
            title = title == null ? "" : title;
            profiles = profiles != null && profiles;
            shapes = shapes == null ? List.of() : shapes.stream().distinct().sorted().toList();
            disabled = disabled == null ? List.of() : disabled.stream().distinct().sorted().toList();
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
    }

    /** Without a decision of an administrator, the server validates each commit and the open projects in the background with all shapes that apply. */
    static final RuleSets DEFAULT = new RuleSets(List.of(new RuleSet("profiles", "All shapes for the profiles of the data", true, null, null,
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
            for (var iri : rule.disabled()) {
                if (!iri.contains(":") || iri.matches(".*[\\s<>\"{}|^`\\\\].*")) {
                    throw new VersionException(Code.INVALID, "This is not the IRI of a shape: " + iri);
                }
            }
        }
        rules = List.copyOf(rules);
    }

    public RuleSet get(String name) {
        return rules.stream().filter(rule -> rule.name().equals(name)).findFirst()
                .orElseThrow(() -> new VersionException(Code.NOT_FOUND, "There is no rule set " + name + "."));
    }

    public static RuleSets of(Graph graph) {
        if (graph.isEmpty()) {
            return DEFAULT;
        }
        return new RuleSets(graph.find(Node.ANY, RDF.type.asNode(), TYPE).mapWith(t -> t.getSubject()).toList().stream()
                .sorted((a, b) -> a.toString().compareTo(b.toString())).map(node -> {
                    var modes = new EnumMap<Trigger, Mode>(Trigger.class);
                    for (var trigger : Trigger.values()) {
                        modes.put(trigger, value(Mode.class, graph, node, trigger.property()));
                    }
                    return new RuleSet(node.toString().replaceFirst("^" + START, ""), WorkingData.value(graph, node, TITLE),
                            "true".equals(WorkingData.value(graph, node, ALL)),
                            WorkingData.values(graph, node, SHAPES).stream().map(iri -> iri.replaceFirst("^" + ProfileCatalog.SHAPES, "")).toList(),
                            WorkingData.values(graph, node, DISABLED), modes.get(Trigger.EDIT), modes.get(Trigger.COMMIT), modes.get(Trigger.BRANCH),
                            modes.get(Trigger.MERGE), modes.get(Trigger.PROJECT), !"false".equals(WorkingData.value(graph, node, ONLY_NEW)), value(Severity.class, graph, node, SEVERITY));
                }).toList());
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
            rule.disabled().forEach(iri -> graph.add(node, DISABLED, NodeFactory.createURI(iri)));
            Map.of(Trigger.EDIT, rule.edit(), Trigger.COMMIT, rule.commit(), Trigger.BRANCH, rule.branch(), Trigger.MERGE, rule.merge(),
                            Trigger.PROJECT, rule.project())
                    .forEach((trigger, mode) -> graph.add(node, trigger.property(), text(mode)));
        }
        return graph;
    }

    private static Node text(Enum<?> value) {
        return NodeFactory.createLiteralString(value.name().toLowerCase(Locale.ROOT));
    }
}
