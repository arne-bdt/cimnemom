package io.github.arnebdt.cimnemom.nmm.move;

import io.github.arnebdt.cimnemom.nmm.config.MoveLimits;
import io.github.arnebdt.cimnemom.nmm.move.MovePreview.Proposal;
import io.github.arnebdt.cimnemom.nmm.move.MovePreview.QuestionKind;
import io.github.arnebdt.cimnemom.nmm.move.Questions.Entry;
import io.github.arnebdt.cimnemom.nmm.move.Questions.Key;
import io.github.arnebdt.cimnemom.nmm.store.ObjectReader;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.riot.out.NodeFmtLib;

/** Finds the objects of the target that can replace the objects that stay. */
// [impl->dsn~move-proposals~2]
final class Replacements {

    private static final int NAMES_IN_QUERY = 1000;

    private record Candidate(Node node, Node type, Set<Triple> statements) {

        String name() {
            return statements.stream().filter(t -> Inputs.isName(t.getPredicate()) && t.getObject().isLiteral()).map(t -> t.getObject().getLiteralLexicalForm()).sorted().findFirst().orElse(null);
        }
    }

    /** A candidate for one object that stays. */
    private record Comparison(Candidate candidate, boolean sameClass, boolean sameName, int sameValues, int values) {

        boolean hasAllValues() {
            return values > 0 && sameValues == values;
        }

        /** Only the class and the name, or the class and all values, tell that the two objects are the same thing. */
        boolean agrees() {
            return sameClass && (sameName || hasAllValues());
        }

        int points() {
            return (sameName ? values + 1 : 0) + sameValues * 2;
        }
    }

    private final MovePlan.Data data;
    private final MoveLimits limits;
    private final Questions questions;
    private final MoveSelection selection;
    /** The graphs that the target can use */
    private final Collection<Node> graphs;

    Replacements(MovePlan.Data data, MoveLimits limits, Questions questions, MoveSelection selection, Collection<Node> graphs) {
        this.data = data;
        this.limits = limits;
        this.questions = questions;
        this.selection = selection;
        this.graphs = graphs;
    }

    private void eachEntry(BiConsumer<Key, Entry> action) {
        questions.groups().forEach((key, group) -> {
            if (key.kind() == QuestionKind.TO_STAYING) {
                group.entries().values().forEach(entry -> action.accept(key, entry));
            }
        });
    }

    /** The classes that the property of a question permits. Without a description of the property, it is only the class of the object. */
    private Set<Node> classes(Key key) {
        var permitted = data.ownership().targets(key.property());
        return key.type() == null || permitted.contains(key.type()) ? permitted : Set.of(key.type());
    }

    void propose() {
        var compared = new LinkedHashMap<Entry, List<Comparison>>();
        var keys = new HashMap<Entry, Key>();
        eachEntry((key, entry) -> keys.put(entry, key));
        questions.groups().forEach((key, group) -> {
            if (key.kind() == QuestionKind.TO_STAYING) {
                compare(key, group.entries().values(), compared);
            }
        });
        compared.forEach((entry, all) -> entry.suggested = sure(all));
        // Two different objects that stay must not become one object without a decision of the user.
        var users = new HashMap<Node, Set<Node>>();
        compared.keySet().stream().filter(entry -> entry.suggested != null).forEach(entry -> users.computeIfAbsent(entry.suggested, node -> new HashSet<>()).add(entry.object));
        compared.forEach((entry, all) -> {
            if (entry.suggested != null && users.get(entry.suggested).size() > 1) {
                entry.suggested = null;
            }
            var sorted = all.stream().sorted(Comparator.comparing((Comparison item) -> !item.candidate().node().equals(entry.suggested)).thenComparing(item -> !item.sameClass())
                    .thenComparing(Comparator.comparingInt(Comparison::points).reversed()).thenComparing(item -> item.candidate().node().toString())).toList();
            // The object that the user selected is always in the list. Thus the user sees its name.
            var use = questions.selected(keys.get(entry), entry.object);
            int number = limits.maxProposals();
            entry.proposals = Stream.concat(sorted.stream().limit(number), sorted.stream().skip(number).filter(item -> item.candidate().node().toString().equals(use)))
                    .map(item -> new Proposal(item.candidate().node().toString(), item.candidate().type().toString(), item.candidate().name(), item.sameName(), item.sameValues(), item.values(),
                            item.candidate().node().equals(entry.suggested))).toList();
        });
    }

    /** The only candidate that agrees, or the only one with the same name and all values. */
    private static Node sure(List<Comparison> all) {
        var found = all.stream().filter(Comparison::agrees).toList();
        if (found.size() > 1) {
            found = found.stream().filter(item -> item.sameName() && item.hasAllValues()).toList();
        }
        return found.size() == 1 ? found.getFirst().candidate().node() : null;
    }

    private void compare(Key key, Collection<Entry> entries, Map<Entry, List<Comparison>> compared) {
        var candidates = candidates(key, entries);
        for (var entry : entries) {
            var name = data.source().name(entry.object);
            var values = data.source().own(entry.object).stream().filter(t -> !Inputs.isName(t.getPredicate()) && isComparable(entry.object, t)).toList();
            compared.put(entry, candidates.stream().map(candidate -> new Comparison(candidate, candidate.type().equals(key.type()), name != null && name.equals(candidate.name()),
                    (int) values.stream().filter(t -> candidate.statements().contains(Triple.create(candidate.node(), t.getPredicate(), t.getObject()))).count(), values.size())).toList());
        }
    }

    /** The identifier is different for each object, and links to the source have no equal value in the target. */
    private boolean isComparable(Node object, Triple t) {
        return !t.getPredicate().equals(Inputs.TYPE) && !t.getObject().isBlank() && !(t.getObject().isLiteral() && object.toString().endsWith(t.getObject().getLiteralLexicalForm()))
                && !(t.getObject().isURI() && data.source().contains(t.getObject()));
    }

    private List<Candidate> candidates(Key key, Collection<Entry> entries) {
        var classes = classes(key);
        if (graphs.isEmpty() || classes.isEmpty()) {
            return List.of();
        }
        var found = new HashMap<Node, Node>();
        // An object with the same name must be in the list, also if there are very many objects of this class.
        var names = entries.stream().flatMap(entry -> data.source().own(entry.object).stream()).filter(t -> Inputs.isName(t.getPredicate()) && t.getObject().isLiteral()).map(Triple::getObject)
                .distinct().limit(limits.maxCandidates()).map(NodeFmtLib::strNT).toList();
        for (int i = 0; i < names.size(); i += NAMES_IN_QUERY) {
            find("VALUES ?n { " + String.join(" ", names.subList(i, Math.min(names.size(), i + NAMES_IN_QUERY))) + " } VALUES ?np { " + ObjectReader.values(data.ownership().names()) + " } ", "?s ?np ?n .",
                    classes, limits.maxCandidates(), found);
        }
        if (key.type() != null) {
            find("", "", Set.of(key.type()), limits.maxCandidates(), found);
        }
        var others = classes.stream().filter(type -> !type.equals(key.type())).collect(Collectors.toSet());
        if (!others.isEmpty() && found.size() < limits.maxCandidates()) {
            find("", "", others, limits.maxCandidates() - found.size(), found);
        }
        var selected = entries.stream().map(entry -> questions.selected(key, entry.object)).filter(Objects::nonNull).distinct().map(MoveRequest::node).toList();
        if (!selected.isEmpty()) {
            find("VALUES ?s { " + ObjectReader.values(selected) + " } ", "", classes, selected.size(), found);
        }
        found.keySet().removeIf(node -> selection.contains(node) || entries.stream().anyMatch(entry -> entry.object.equals(node)));
        var statements = new HashMap<Node, Set<Triple>>();
        data.budget().construct(found.keySet(), graphs, "?s ?p ?o", "VALUES ?s { %s } ?s ?p ?o").forEach(t -> statements.computeIfAbsent(t.getSubject(), node -> new HashSet<>()).add(t));
        return found.entrySet().stream().map(item -> new Candidate(item.getKey(), item.getValue(), statements.getOrDefault(item.getKey(), Set.of()))).toList();
    }

    private void find(String values, String pattern, Set<Node> classes, int maximum, Map<Node, Node> found) {
        data.budget().construct("CONSTRUCT { ?s a ?t } { { SELECT DISTINCT ?s ?t { " + values + "VALUES ?t { " + ObjectReader.values(classes) + " } VALUES ?g { " + ObjectReader.values(graphs)
                + " } GRAPH ?g { " + pattern + " ?s a ?t } } LIMIT " + maximum + " } }").forEach(t -> found.putIfAbsent(t.getSubject(), t.getObject()));
    }

    /**
     * Examine the answers. An object that a user selected must exist, and the property must permit its class.
     *
     * @return the replacements for each question
     */
    Map<Key, Set<Node>> examine() {
        var used = new HashMap<Key, Set<Node>>();
        var replaced = new HashMap<Node, Set<Node>>();
        var answered = new LinkedHashMap<Entry, Node>();
        eachEntry((key, entry) -> {
            var use = questions.replacement(key, entry);
            if (use != null) {
                var node = MoveRequest.node(use);
                used.computeIfAbsent(key, k -> new HashSet<>()).add(node);
                replaced.computeIfAbsent(node, n -> new HashSet<>()).add(entry.object);
                answered.put(entry, node);
            }
        });
        var types = new HashMap<Node, Set<Node>>();
        data.budget().construct(replaced.keySet(), graphs, "?s a ?t", "VALUES ?s { %s } ?s a ?t").forEach(t -> types.computeIfAbsent(t.getSubject(), node -> new HashSet<>()).add(t.getObject()));
        used.forEach((key, nodes) -> nodes.stream().filter(node -> types.getOrDefault(node, Set.of()).stream().noneMatch(classes(key)::contains)).findFirst().ifPresent(node -> {
            throw MoveRequest.invalid("The target contains no object " + node + " with a class that the property " + key.property() + " permits.");
        }));
        answered.forEach((entry, node) -> {
            var others = new ArrayList<>(replaced.get(node));
            others.remove(entry.object);
            entry.joined = others.isEmpty() ? null : others.stream().map(data.source()::item).sorted(Comparator.comparing(MovePreview.Item::object)).toList();
        });
        return used;
    }
}
