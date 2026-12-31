package io.github.arnebdt.cimnemom.nmm.move;

import de.soptim.opencgmes.cimxml.graph.CimHeaderForm;
import io.github.arnebdt.cimnemom.nmm.model.ModelHeaders;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.move.MovePreview.Amount;
import io.github.arnebdt.cimnemom.nmm.move.MovePreview.Problem;
import io.github.arnebdt.cimnemom.nmm.move.MovePreview.ProblemKind;
import io.github.arnebdt.cimnemom.nmm.move.MovePreview.QuestionKind;
import io.github.arnebdt.cimnemom.nmm.move.MoveRequest.Choice;
import io.github.arnebdt.cimnemom.nmm.move.Questions.Key;
import io.github.arnebdt.cimnemom.nmm.store.ObjectReader;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.web.Access.Operation;
import io.github.arnebdt.cimnemom.web.Access;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.vocabulary.DCTerms;
import org.apache.jena.vocabulary.RDF;

/** The changes of all graphs for a move. The statements go from the graph of the source into the graph of the target, and the identifiers stay the same. */
// [impl->dsn~move-commit~3]
final class MoveChanges {

    private static final List<Choice> SIDES = List.of(Choice.SOURCE, Choice.TARGET);

    private final MoveRequest request;
    private final MovePlan plan;
    private final Scope scope;
    private final MovePlan.Data data;
    /** What the user can read and change */
    private final Access access;
    private final BorderChanges borders;
    private final Changes changes = new Changes();
    private final List<Amount> amounts = new ArrayList<>();
    private final Map<Node, Set<Operation>> needed = new HashMap<>();
    private final Set<Part> created = new LinkedHashSet<>();
    /** What the move writes into a graph of the target that gets the data of more than one graph: the values by object and property */
    private final Map<Node, Map<Node, Map<Node, Set<Object>>>> written = new HashMap<>();
    /** The number of the graphs of the source for each graph of the target */
    private final Map<Node, Integer> sources = new HashMap<>();
    /** The first difference between the times of the source, for each graph of the target */
    private final Map<Node, String> differentTimes = new LinkedHashMap<>();
    /** The data that each changed data uses after the move */
    private final Map<Part, Set<Node>> links = new HashMap<>();
    /** The objects that move, for each profile */
    private final Map<String, List<Node>> objects = new HashMap<>();
    /** The statements about the objects that the target gets as a copy, for each profile */
    private final Map<String, Statements> copied = new HashMap<>();
    private final Map<String, Statements> sourceStatements = new HashMap<>();
    private final Map<String, Statements> targetStatements = new HashMap<>();

    /** The statements about the moved objects in the graphs of one profile. A move can have some thousand times, thus one query reads the next graphs also. */
    private final class Statements {

        private final List<Node> graphs;
        private final List<Node> objects;
        private Map<Node, List<Triple>> read = Map.of();

        Statements(Collection<Node> graphs, List<Node> objects) {
            this.graphs = List.copyOf(graphs);
            this.objects = objects;
        }

        List<Triple> of(Node graph) {
            if (!read.containsKey(graph)) {
                int start = graphs.indexOf(graph);
                read = data.budget().complete(graphs.subList(start, Math.min(graphs.size(), start + ObjectReader.graphsInQuery(objects.size()))), objects);
            }
            return read.get(graph);
        }
    }

    MoveChanges(MoveRequest request, MovePlan plan, Scope scope, MovePlan.Data data, Access access) {
        this.request = request;
        this.plan = plan;
        this.scope = scope;
        this.data = data;
        this.access = access;
        scope.pairs().values().forEach(targets -> targets.forEach(to -> sources.merge(to.model(), 1, Integer::sum)));
        var pairs = scope.pairs().entrySet().stream().filter(pair -> access.canRead(pair.getKey().part().model())).collect(Collectors.groupingBy(pair -> pair.getKey().part().profile()));
        pairs.forEach((profile, all) -> {
            var wanted = plan.objects().stream().filter(node -> plan.moves(node, profile)).toList();
            objects.put(profile, wanted);
            var copies = plan.copies().keySet().stream().filter(node -> plan.moves(node, profile)).toList();
            if (!copies.isEmpty()) {
                copied.put(profile, new Statements(all.stream().map(pair -> pair.getKey().part().model()).toList(), copies));
            }
            sourceStatements.put(profile, new Statements(all.stream().map(pair -> pair.getKey().part().model()).toList(), wanted));
            targetStatements.put(profile, new Statements(all.stream().flatMap(pair -> pair.getValue().stream()).map(Part::model).filter(this::isPresent).distinct().toList(), wanted));
        });
        scope.pairs().forEach((from, targets) -> {
            if (access.canRead(from.part().model())) {
                move(from, targets);
            }
        });
        differentTimes.values().forEach(text -> plan.problems().add(new Problem(ProblemKind.TIMES, text, null, null, null)));
        describe();
        borders = new BorderChanges(request, plan, scope, data, access, this);
        examineRights();
    }

    MovePlan plan() {
        return plan;
    }

    BorderChanges borders() {
        return borders;
    }

    /** The rights that the changes of a graph need. */
    void need(Node graph, Operation operation) {
        needed.computeIfAbsent(graph, g -> new HashSet<>()).add(operation);
    }

    Changes changes() {
        return changes;
    }

    List<Amount> amounts() {
        return amounts;
    }

    private void move(WorkingData from, Set<Part> targets) {
        var profile = from.part().profile();
        var wanted = objects.get(profile);
        var statements = sourceStatements.get(profile).of(from.part().model());
        if (statements.isEmpty()) {
            targets.forEach(to -> compare(to.model(), Map.of(), wanted));
            return;
        }
        statements.forEach(changes.in(from.part().model())::delete);
        needed.computeIfAbsent(from.part().model(), graph -> new HashSet<>()).add(Operation.DELETE);
        var replacements = plan.replacementsByProperty(profile);
        int replaced = 0;
        var moved = new ArrayList<Triple>();
        for (var t : statements) {
            var other = plan.copies().getOrDefault(t.getObject(), replacements.getOrDefault(t.getPredicate(), Map.of()).get(t.getObject()));
            moved.add(other == null ? t : Triple.create(t.getSubject(), t.getPredicate(), other));
            replaced += other == null || other.equals(t.getObject()) ? 0 : 1;
        }
        var copies = copied.containsKey(profile) ? copied.get(profile).of(from.part().model()).stream().map(t -> copy(t, replacements)).toList() : List.<Triple>of();
        for (var to : targets) {
            var known = scope.inputs().get(to.model());
            // The information of a boundary and of common data is not sufficient for a new grid.
            if (known == null && !(request.from().isGrid() && request.to().isGrid())) {
                plan.problems().add(new Problem(ProblemKind.NO_DATA, "The target has no data for the profile " + profile + ".", null, null, List.of(profile)));
                continue;
            }
            if (known == null) {
                created.add(to);
            }
            write(from, to, moved, copies, wanted, replaced);
        }
    }

    /** The same statement about the copy. A literal with the identifier of the object gets the new one. */
    // [impl->dsn~move-copies~1]
    private Triple copy(Triple t, Map<Node, Map<Node, Node>> replacements) {
        var subject = plan.copies().getOrDefault(t.getSubject(), t.getSubject());
        var object = plan.copies().getOrDefault(t.getObject(), replacements.getOrDefault(t.getPredicate(), Map.of()).getOrDefault(t.getObject(), t.getObject()));
        if (object.isLiteral() && !subject.equals(t.getSubject())) {
            var old = t.getSubject().toString();
            var text = object.getLiteralLexicalForm();
            var name = old.substring(old.lastIndexOf(':') + 1);
            if (text.equals(old) || text.equals(name) || text.equals("_" + name)) {
                var next = subject.toString();
                object = NodeFactory.createLiteralDT(text.replace(name, next.substring(next.lastIndexOf(':') + 1)), object.getLiteralDatatype());
            }
        }
        return Triple.create(subject, t.getPredicate(), object);
    }

    private void write(WorkingData from, Part to, List<Triple> moved, List<Triple> copies, List<Node> objects, int replaced) {
        var graph = to.model();
        boolean canRead = isPresent(graph);
        var present = canRead ? targetStatements.get(from.part().profile()).of(graph) : List.<Triple>of();
        var old = index(present);
        var next = index(copies.isEmpty() ? moved : Stream.concat(moved.stream(), copies.stream()).toList());
        var known = compare(graph, next, objects);
        int equal = 0;
        for (var item : next.entrySet()) {
            var node = item.getKey();
            if (node.isBlank() || known.contains(node)) {
                continue;
            }
            for (var property : item.getValue().entrySet()) {
                var values = property.getValue();
                var before = old.getOrDefault(node, Map.of()).getOrDefault(property.getKey(), Set.of());
                if (before.equals(values)) {
                    equal += values.size();
                } else if (before.isEmpty() || data.ownership().hasManyValues(property.getKey())) {
                    values.stream().filter(value -> !before.contains(value)).forEach(value -> add(graph, node, property.getKey(), value, next));
                } else {
                    var key = new Key(QuestionKind.VALUE, to.profile(), data.source().type(node), property.getKey());
                    var entry = plan.questions().add(key, node, SIDES, null);
                    entry.source = merge(entry.source, values);
                    entry.target = merge(entry.target, before);
                    var side = plan.questions().choice(key, node);
                    if (side == Choice.SOURCE) {
                        before.forEach(value -> delete(graph, node, property.getKey(), value, old));
                        values.forEach(value -> add(graph, node, property.getKey(), value, next));
                    } else {
                        replaced += values.size();
                    }
                }
            }
            needed.computeIfAbsent(graph, g -> EnumSet.of(Operation.READ)).add(old.containsKey(node) ? Operation.UPDATE : Operation.CREATE);
        }
        amounts.add(new Amount(from.part().model().toString(), graph.toString(), to.profile(), (int) moved.stream().map(Triple::getSubject).filter(Node::isURI).distinct().count(), moved.size(), equal, replaced,
                !canRead));
    }

    /** Test if the target has this data and if the user can read it. */
    private boolean isPresent(Node graph) {
        return access.canRead(graph) && scope.inputs().containsKey(graph);
    }

    private static List<Node> merge(List<Node> known, Set<Node> more) {
        return Stream.concat(known == null ? Stream.empty() : known.stream(), more.stream()).distinct().sorted(Comparator.comparing(Node::toString)).toList();
    }

    /**
     * Compare the data of one more time with the data that the same graph of the target already got. A grid must contain the same objects at all of these times. Otherwise, an object
     * is suddenly there at a time without it. A boundary and common data always apply to all later times, thus a new object is no difference there.
     *
     * @return the objects that the move already wrote
     */
    // [impl->dsn~move-times~2]
    private Set<Node> compare(Node graph, Map<Node, Map<Node, Set<Node>>> next, List<Node> wanted) {
        if (sources.getOrDefault(graph, 0) < 2) {
            return Set.of();
        }
        var known = written.get(graph);
        boolean isFirst = known == null;
        var before = isFirst ? new HashMap<Node, Map<Node, Set<Object>>>() : known;
        var done = Set.copyOf(before.keySet());
        for (var node : wanted) {
            var values = new HashMap<Node, Set<Object>>();
            next.getOrDefault(node, Map.of()).forEach((property, all) -> values.put(property, all.stream().map(value -> content(value, next, Set.of())).collect(Collectors.toSet())));
            var other = before.get(node);
            if (other == null && !values.isEmpty()) {
                before.put(node, values);
            }
            boolean isAbsent = other == null || values.isEmpty();
            if (isFirst || Objects.equals(other, values) || other == null && values.isEmpty() || isAbsent && !request.to().isGrid()) {
                continue;
            }
            var example = isAbsent ? "The object " + node + " is not in the source at each of these times."
                    : "Example: " + node + " " + Stream.concat(other.keySet().stream(), values.keySet().stream()).filter(property -> !Objects.equals(other.get(property), values.get(property)))
                            .map(Node::toString).sorted().findFirst().orElseThrow() + ".";
            differentTimes.putIfAbsent(graph, "The target has only one graph " + graph + ", but the source has different values for its times. " + example);
        }
        written.put(graph, before);
        return done;
    }

    /** The value itself, or the content of a blank node. Two graphs have different names for equal blank nodes. */
    private static Object content(Node value, Map<Node, Map<Node, Set<Node>>> all, Set<Node> users) {
        if (!value.isBlank() || users.contains(value)) {
            return value.isBlank() ? "" : value;
        }
        var next = new HashSet<>(users);
        next.add(value);
        return all.getOrDefault(value, Map.of()).entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, item -> item.getValue().stream().map(object -> content(object, all, next)).collect(Collectors.toSet())));
    }

    /** The values of each property of each subject. */
    private static Map<Node, Map<Node, Set<Node>>> index(Collection<Triple> triples) {
        return triples.stream().collect(Collectors.groupingBy(Triple::getSubject, Collectors.groupingBy(Triple::getPredicate, Collectors.mapping(Triple::getObject, Collectors.toSet()))));
    }

    /** Add a value. A blank node brings its own statements with it. */
    private void add(Node graph, Node subject, Node property, Node value, Map<Node, Map<Node, Set<Node>>> all) {
        changes.in(graph).add(Triple.create(subject, property, value));
        nested(value, all).forEach(changes.in(graph)::add);
    }

    private void delete(Node graph, Node subject, Node property, Node value, Map<Node, Map<Node, Set<Node>>> all) {
        changes.in(graph).delete(Triple.create(subject, property, value));
        nested(value, all).forEach(changes.in(graph)::delete);
    }

    private static List<Triple> nested(Node value, Map<Node, Map<Node, Set<Node>>> all) {
        var result = new ArrayList<Triple>();
        var done = new HashSet<Node>();
        var next = new ArrayList<>(List.of(value));
        while (!next.isEmpty()) {
            var node = next.removeLast();
            if (node.isBlank() && done.add(node)) {
                all.getOrDefault(node, Map.of()).forEach((property, values) -> values.forEach(object -> {
                    result.add(Triple.create(node, property, object));
                    next.add(object);
                }));
            }
        }
        return result;
    }

    // [impl->dsn~move-rights~2]
    private void examineRights() {
        needed.forEach((graph, operations) -> {
            var missing = operations.stream().filter(operation -> !access.operations(graph.toString()).contains(operation)).sorted().toList();
            if (!missing.isEmpty()) {
                plan.problems().add(new Problem(ProblemKind.RIGHTS, "You do not have the permission " + missing.stream().map(Operation::name).collect(Collectors.joining(", "))
                        + " for the graph " + graph + ".", graph.toString(), missing, null));
            }
        });
    }

    // The information about the data

    /** Make the information of new data, and add the links to all data that the objects need at their new place. */
    private void describe() {
        scope.pairs().forEach((from, targets) -> {
            var profile = from.part().profile();
            if (!changes.graphs().containsKey(from.part().model())) {
                return;
            }
            if (plan.needsTarget(profile)) {
                use(from.part(), targets.stream().map(Part::model).filter(scope.inputs()::containsKey).toList(), true);
            }
            for (var to : targets) {
                if (created.contains(to) && !changes.graphs().containsKey(to.info())) {
                    var info = header(from, to);
                    info.find().forEach(changes.in(to.info())::add);
                    info.find(to.model(), WorkingData.USES, Node.ANY).forEach(t -> links(to).add(WorkingData.Link.of(t.getObject()).graph()));
                }
                if (created.contains(to) || scope.inputs().containsKey(to.model())) {
                    var near = scope.near().getOrDefault(to, Set.of());
                    var graphs = plan.needed(profile).stream().filter(graph -> near.contains(graph) && !request.to().contains(Part.of(graph).orElseThrow()))
                            .collect(Collectors.groupingBy(graph -> Part.of(graph).orElseThrow().series()));
                    graphs.forEach((series, versions) -> use(to, versions, from.links().stream().anyMatch(link -> link.part().series().equals(series))));
                }
            }
        });
    }

    /** Data that uses a boundary point needs a link to its boundary. */
    void useBoundary(Part user, Part boundary) {
        use(user, List.of(boundary.model()), true);
    }

    private Set<Node> links(Part user) {
        return links.computeIfAbsent(user, part -> {
            var known = scope.inputs().get(part.model());
            return known == null ? new HashSet<>() : known.links().stream().map(WorkingData.Link::graph).collect(Collectors.toCollection(HashSet::new));
        });
    }

    /**
     * Add a link to a boundary or to common data. The scenario time selects the version. The link only tells that the data is necessary.
     *
     * @param versions    the versions of the same data that apply at the times of the user
     * @param isNecessary true if the data must have a link
     */
    // [impl->dsn~move-commit~3]
    private void use(Part user, List<Node> versions, boolean isNecessary) {
        var known = links(user);
        if (versions.isEmpty() || versions.size() > 1 && !isNecessary
                || known.stream().anyMatch(graph -> Part.of(graph).orElseThrow().series().equals(Part.of(versions.getFirst()).orElseThrow().series()))) {
            return;
        }
        var first = versions.stream().map(graph -> Part.of(graph).orElseThrow()).min(Comparator.comparing(Part::time)).orElseThrow().model();
        known.add(first);
        changes.in(user.info()).add(Triple.create(user.model(), WorkingData.USES, first));
    }

    /** The target gets only the profile and the time of the source. Other properties, for example a title, describe the source. */
    private Graph header(WorkingData from, Part to) {
        var form = from.form();
        var info = GraphMemFactory.createDefaultGraphSameTerm();
        from.newHeader(to.model()).find(to.model(), Node.ANY, Node.ANY).forEach(t -> {
            if (Set.of(RDF.type.asNode(), ModelHeaders.PROFILE, DCTerms.conformsTo.asNode(), CimHeaderForm.PREDICATE_KEYWORD).contains(t.getPredicate())) {
                info.add(t);
            } else if (t.getPredicate().equals(form.identity())) {
                info.add(t.getSubject(), t.getPredicate(), t.getObject().isURI() ? NodeFactory.createURI(request.to().mas()) : NodeFactory.createLiteralString(request.to().mas()));
            }
        });
        // The header of a new model has no time.
        List.of(form.start(), form.end() == null ? form.start() : form.end())
                .forEach(property -> from.info().find(from.part().model(), property, Node.ANY).forEach(t -> info.add(to.model(), property, t.getObject())));
        var near = scope.near().getOrDefault(to, Set.of());
        for (var link : from.links()) {
            var own = scope.targetsOf(link.graph());
            // The data with the same time is the best one. Data can use only one version of other data.
            own.stream().filter(other -> near.contains(other.model()) && (created.contains(other) || scope.inputs().containsKey(other.model())))
                    .max(Comparator.comparing((Part other) -> other.time().equals(to.time())).thenComparing(Part::time)).ifPresent(other -> info.add(to.model(), WorkingData.USES, other.model()));
            if (own.isEmpty() && link.part().kind() != Part.Kind.GRID) {
                // The moved objects can need the content for which somebody made them.
                info.add(to.model(), WorkingData.USES, link.node());
            }
        }
        return info;
    }
}
