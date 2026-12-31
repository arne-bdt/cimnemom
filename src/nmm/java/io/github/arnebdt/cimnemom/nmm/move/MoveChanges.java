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
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.web.Access.Operation;
import io.github.arnebdt.cimnemom.web.Access;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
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
// [impl->dsn~move-commit~4]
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
    /** The data that each changed data uses after the move */
    private final Map<Part, Set<Node>> links = new HashMap<>();
    /** The objects that move, for each profile */
    private final Map<String, List<Node>> objects = new HashMap<>();
    MoveChanges(MoveRequest request, MovePlan plan, Scope scope, MovePlan.Data data, Access access) {
        this.request = request;
        this.plan = plan;
        this.scope = scope;
        this.data = data;
        this.access = access;
        scope.pairs().forEach((from, to) -> {
            if (access.canRead(from.part().model())) {
                objects.put(from.part().profile(), plan.objects().stream().filter(node -> plan.moves(node, from.part().profile())).toList());
                move(from, to);
            }
        });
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

    /** The statements about some objects in one graph. */
    private List<Triple> read(Part part, List<Node> wanted) {
        return wanted.isEmpty() ? List.of() : data.budget().complete(List.of(part.model()), wanted).get(part.model());
    }

    private void move(WorkingData from, Part to) {
        var profile = from.part().profile();
        var statements = read(from.part(), objects.get(profile));
        if (statements.isEmpty()) {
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
        var copies = read(from.part(), plan.copies().keySet().stream().filter(node -> plan.moves(node, profile)).toList()).stream().map(t -> copy(t, replacements)).toList();
        boolean isNew = !scope.inputs().containsKey(to.model());
        // The information of a boundary and of common data is not sufficient for a new grid.
        if (isNew && !(request.from().isGrid() && request.to().isGrid())) {
            plan.problems().add(new Problem(ProblemKind.NO_DATA, "The target has no data for the profile " + profile + ".", null, null, List.of(profile)));
            return;
        }
        if (isNew) {
            created.add(to);
        }
        write(from, to, moved, copies, replaced);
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

    private void write(WorkingData from, Part to, List<Triple> moved, List<Triple> copies, int replaced) {
        var graph = to.model();
        boolean canRead = isPresent(graph);
        var present = canRead ? read(to, objects.get(from.part().profile())) : List.<Triple>of();
        var old = index(present);
        var next = index(copies.isEmpty() ? moved : Stream.concat(moved.stream(), copies.stream()).toList());
        int equal = 0;
        for (var item : next.entrySet()) {
            var node = item.getKey();
            if (node.isBlank()) {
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
        scope.pairs().forEach((from, to) -> {
            var profile = from.part().profile();
            if (!changes.graphs().containsKey(from.part().model())) {
                return;
            }
            if (plan.needsTarget(profile) && scope.inputs().containsKey(to.model())) {
                use(from.part(), to);
            }
            if (created.contains(to)) {
                var info = header(from, to);
                info.find().forEach(changes.in(to.info())::add);
                info.find(to.model(), WorkingData.USES, Node.ANY).forEach(t -> links(to).add(WorkingData.Link.of(t.getObject()).graph()));
            }
            if (created.contains(to) || scope.inputs().containsKey(to.model())) {
                plan.needed(profile).stream().filter(scope.near()::contains).map(graph -> Part.of(graph).orElseThrow()).filter(part -> !request.to().contains(part)).forEach(part -> use(to, part));
            }
        });
    }

    /** Data that uses a boundary point needs a link to its boundary. */
    void useBoundary(Part user, Part boundary) {
        use(user, boundary);
    }

    private Set<Node> links(Part user) {
        return links.computeIfAbsent(user, part -> {
            var known = scope.inputs().get(part.model());
            return known == null ? new HashSet<>() : known.links().stream().map(WorkingData.Link::graph).collect(Collectors.toCollection(HashSet::new));
        });
    }

    /** Add a link to other data. It only tells that the data is necessary. */
    // [impl->dsn~move-commit~4]
    private void use(Part user, Part other) {
        if (links(user).add(other.model())) {
            changes.in(user.info()).add(Triple.create(user.model(), WorkingData.USES, other.model()));
        }
    }

    /** The target gets only the profile of the source. Other properties, for example a title, describe the source. */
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
        for (var link : from.links()) {
            var own = request.from().contains(link.part()) ? new Part(request.to().type(), link.part().profile(), request.to().owner(), "") : null;
            if (own != null && (created.contains(own) || scope.inputs().containsKey(own.model()))) {
                info.add(to.model(), WorkingData.USES, own.model());
            } else if (own == null && link.part().kind() != Part.Kind.GRID) {
                // The moved objects can need the content for which somebody made them.
                info.add(to.model(), WorkingData.USES, link.node());
            }
        }
        return info;
    }
}
