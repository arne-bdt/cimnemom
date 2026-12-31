package io.github.arnebdt.cimnemom.nmm.move;

import de.soptim.opencgmes.cimxml.graph.CimHeaderForm;
import io.github.arnebdt.cimnemom.nmm.model.ModelHeaders;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.move.BorderOffer.Boundary;
import io.github.arnebdt.cimnemom.nmm.move.MovePreview.BorderPoint;
import io.github.arnebdt.cimnemom.nmm.move.MovePreview.Created;
import io.github.arnebdt.cimnemom.nmm.move.MovePreview.CreatedValue;
import io.github.arnebdt.cimnemom.nmm.move.MovePreview.OpenLink;
import io.github.arnebdt.cimnemom.nmm.store.ObjectReader;
import io.github.arnebdt.cimnemom.web.Access.Operation;
import io.github.arnebdt.cimnemom.web.Access;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.DatasetGraphFactory;
import org.apache.jena.sparql.core.Quad;
import org.apache.jena.sparql.core.Var;
import org.apache.jena.sparql.exec.UpdateExec;
import org.apache.jena.sparql.syntax.syntaxtransform.UpdateTransformOps;
import org.apache.jena.update.UpdateRequest;
import org.apache.jena.vocabulary.DCTerms;
import org.apache.jena.vocabulary.RDF;
import org.apache.jena.vocabulary.RDFS;

/**
 * Makes the new boundary points of a move, and removes the old ones.
 *
 * <p>The service reads the objects near each node, and adds the changes of the move. Then it executes the template in memory, one time for each scenario time. The difference is the
 * change. Thus the preview shows exactly what the move writes.
 */
// [impl->dsn~move-border-points~2]
final class BorderChanges {

    private static final Node WORK = NodeFactory.createURI("urn:cimnemom:work");
    private static final Node NOTES = NodeFactory.createURI("urn:cimnemom:notes");
    private static final Node SHARED = NodeFactory.createURI("urn:cimnemom:shared");
    /** A graph that does not exist at this time. The template reads nothing from it, and the service ignores what it writes there. */
    private static final String ABSENT = "urn:cimnemom:absent:";
    private static final Node TYPE = Inputs.TYPE;

    /** The change of one node at one time: the statements of all graphs before and after it. */
    private record Difference(Map<Node, Set<Triple>> before, Map<Node, Set<Triple>> after, Set<Triple> notes) {

        /** The objects that have a class only on one side, and the graph with it. Other profiles, for example SSH, also name the class. Thus each profile counts alone. */
        Map<Node, Node> missing(boolean isAfter) {
            var known = typed(isAfter ? before : after).keySet();
            var found = typed(isAfter ? after : before);
            found.keySet().removeAll(known);
            var result = new LinkedHashMap<Node, Node>();
            found.forEach((key, graph) -> result.putIfAbsent(key.object(), graph));
            return result;
        }

        private record Typed(Node object, String profile) {
        }

        private static Map<Typed, Node> typed(Map<Node, Set<Triple>> graphs) {
            var result = new LinkedHashMap<Typed, Node>();
            graphs.forEach((graph, statements) -> {
                var profile = Part.of(graph).orElseThrow().profile();
                statements.stream().filter(t -> t.getPredicate().equals(TYPE)).forEach(t -> result.putIfAbsent(new Typed(t.getSubject(), profile), graph));
            });
            return result;
        }

        Set<Triple> added(Node graph) {
            return difference(after.get(graph), before.get(graph));
        }

        Set<Triple> deleted(Node graph) {
            return difference(before.get(graph), after.get(graph));
        }

        private static Set<Triple> difference(Set<Triple> one, Set<Triple> other) {
            var result = new LinkedHashSet<>(one);
            result.removeAll(other);
            return result;
        }
    }

    private final MoveRequest request;
    private final MovePlan plan;
    private final Scope scope;
    private final MovePlan.Data data;
    private final Access access;
    private final MoveChanges changes;
    private final List<BorderPoint> points = new ArrayList<>();
    private final Map<Node, Set<Triple>> added = new LinkedHashMap<>();
    private final Map<Node, Set<Triple>> deleted = new LinkedHashMap<>();
    /** The single values that the move already writes. The data of more times can use the same graph. */
    private final Map<Node, Set<List<Node>>> written = new HashMap<>();
    private final Map<Node, Set<Triple>> stored = new HashMap<>();
    /** The last graph of each role. The most graphs apply to many times. */
    private final Map<String, Map.Entry<Node, Set<Triple>>> bases = new HashMap<>();
    private final Map<Node, Set<Triple>> results = new HashMap<>();
    /** The data that needs a link to a boundary */
    private final Map<Part, Set<Part>> users = new LinkedHashMap<>();
    private final Set<Part> made = new LinkedHashSet<>();
    private final List<OpenLink> links = new ArrayList<>();
    private final Set<Node> objects;
    private final Set<Node> connected = new HashSet<>();
    /** The nodes of each boundary where the two authorities already have equipment */
    private final Map<Boundary, Set<Node>> shared = new HashMap<>();
    /** The objects that the move takes out of the data */
    private final Set<String> gone = new HashSet<>();

    BorderChanges(MoveRequest request, MovePlan plan, Scope scope, MovePlan.Data data, Access access, MoveChanges changes) {
        this.request = request;
        this.plan = plan;
        this.scope = scope;
        this.data = data;
        this.access = access;
        this.changes = changes;
        var old = plan.oldBorders();
        var nodes = Stream.concat(plan.borders().keySet().stream(), old.keySet().stream().map(entry -> entry.object)).collect(Collectors.toSet());
        this.objects = nodes.isEmpty() ? Set.of() : neighbors(nodes);
        plan.borders().forEach(this::make);
        old.forEach(this::remove);
        if (!nodes.isEmpty()) {
            write();
        }
    }

    List<BorderPoint> points() {
        return points;
    }

    /** The links to removed objects that the target still contains. */
    List<OpenLink> links() {
        return links;
    }

    /** The objects that the answers REMOVE take out of the data. */
    Set<String> gone() {
        return gone;
    }

    // What the template can see

    /** The objects near some nodes: the equipment with its other parts, the objects that use a part, and everything that these objects refer to. */
    private Set<Node> neighbors(Set<Node> nodes) {
        var places = List.of(data.source(), data.target());
        var found = new HashSet<>(nodes);
        load(places, nodes);
        connected.addAll(users(places, nodes));
        load(places, connected);
        var equipment = targets(places, connected);
        load(places, equipment);
        equipment.removeIf(node -> places.stream().anyMatch(place -> data.ownership().isContainer(place.type(node))) || nodes.contains(node));
        equipment.addAll(connected);
        found.addAll(equipment);
        found.addAll(users(places, equipment));
        // Some objects are not near the node, for example the control area of a grid.
        var reads = plan.borders().values().stream().flatMap(decision -> decision.boundary().template().reads().stream()).distinct().toList();
        places.forEach(place -> data.budget().construct(reads, place.graphs(), "?o a ?type", "VALUES ?type { %s } ?o a ?type").forEach(t -> found.add(t.getSubject())));
        // Equipment can also use the container of an old boundary point.
        var containers = plan.oldBorders().keySet().stream().flatMap(entry -> data.others().own(entry.object).stream()).map(Triple::getObject).filter(Node::isURI).collect(Collectors.toSet());
        load(List.of(data.source(), data.target(), data.others()), containers);
        containers.removeIf(node -> !data.ownership().isContainer(data.others().type(node)) || places.stream().anyMatch(place -> place.contains(node)));
        found.addAll(users(places, containers));
        var open = Set.copyOf(found);
        while (!open.isEmpty()) {
            load(places, open);
            var next = targets(places, open);
            load(places, next);
            next.removeIf(node -> places.stream().noneMatch(place -> place.contains(node)) || !found.add(node));
            open = next;
        }
        return found;
    }

    private static void load(List<Inputs> places, Collection<Node> nodes) {
        places.forEach(place -> place.load(nodes));
    }

    private static Set<Node> users(List<Inputs> places, Set<Node> nodes) {
        return places.stream().flatMap(place -> place.uses(nodes).stream()).map(use -> use.link().getSubject()).collect(Collectors.toSet());
    }

    private static Set<Node> targets(List<Inputs> places, Collection<Node> nodes) {
        return nodes.stream().flatMap(node -> places.stream().flatMap(place -> place.own(node).stream())).filter(t -> t.getObject().isURI() && !t.getPredicate().equals(TYPE)).map(Triple::getObject)
                .collect(Collectors.toCollection(HashSet::new));
    }

    /** The statements of a graph after the move, only about the near objects. A boundary is complete, because it is small. */
    private Set<Triple> base(String role, Node graph) {
        var known = bases.get(role);
        if (known != null && known.getKey().equals(graph)) {
            return known.getValue();
        }
        var part = Part.of(graph).orElseThrow();
        var present = !scope.inputs().containsKey(graph) || !access.canRead(graph) ? List.<Triple>of() : part.kind() == Part.Kind.BOUNDARY
                ? data.budget().construct("CONSTRUCT { ?s ?p ?o } { GRAPH <" + graph.getURI() + "> { ?s ?p ?o } }") : data.budget().complete(List.of(graph), objects).get(graph);
        stored.put(graph, Set.copyOf(present));
        var result = new LinkedHashSet<>(present);
        var change = changes.changes().graphs().get(graph);
        if (change != null) {
            result.removeAll(change.deletions());
            var wanted = new HashSet<>(objects);
            plan.copies().forEach((original, copy) -> {
                if (objects.contains(original)) {
                    wanted.add(copy);
                }
            });
            change.additions().stream().filter(t -> wanted.contains(t.getSubject())).forEach(result::add);
        }
        bases.put(role, Map.entry(graph, result));
        return result;
    }

    /** The result with the flows of the terminals: first the one of the source, and then the others. */
    private Set<Triple> result(Scope.At at, String profile) {
        return at.results().stream().filter(item -> item.part().profile().equals(profile) && access.canRead(item.part().model()) && ObjectReader.isSafe(item.part().model()))
                .sorted(Comparator.comparing((WorkingData item) -> !request.from().contains(item.part())).thenComparing(item -> item.part().model().toString()))
                .map(item -> results.computeIfAbsent(item.part().model(), graph -> Set.copyOf(data.budget().construct(connected, List.of(graph), "?s ?p ?o", "VALUES ?t { %s } ?s ?q ?t . ?s ?p ?o"))))
                .filter(statements -> !statements.isEmpty()).findFirst().orElse(Set.of());
    }

    // The template

    private void make(Node node, BorderOffer.Decision decision) {
        var boundary = decision.boundary();
        var created = new LinkedHashMap<Node, Created>();
        var notes = new LinkedHashSet<String>();
        execute(boundary.template().make(), node, boundary, decision.option(), difference -> {
            if (!isIn(difference.before(), node, Part.Kind.GRID)) {
                // The grid does not contain the node at this time.
                return;
            }
            examineResult(difference, node, boundary, Part.Kind.BOUNDARY);
            take(difference);
            if (created.isEmpty()) {
                created.putAll(created(difference, node, boundary));
                examine(difference, node, boundary, created);
            }
            notes.addAll(texts(difference.notes()));
        });
        points.add(new BorderPoint(data.source().item(node), boundary.mas(), boundary.isNew(), decision.option(), List.copyOf(created.values()), List.copyOf(notes)));
    }

    private static List<String> texts(Set<Triple> notes) {
        return notes.stream().filter(t -> t.getPredicate().equals(RDFS.comment.asNode())).map(t -> t.getObject().getLiteralLexicalForm()).sorted().toList();
    }

    private void remove(Questions.Entry entry, boolean isWanted) {
        var boundary = plan.boundaryOf(entry.object);
        var removed = new LinkedHashMap<Node, MovePreview.Item>();
        var notes = new LinkedHashSet<String>();
        execute(boundary.template().remove(), entry.object, boundary, boundary.template().options().getFirst().id(), difference -> {
            if (!isIn(difference.before(), entry.object, Part.Kind.BOUNDARY)) {
                return;
            }
            var gone = difference.missing(false);
            // More than one profile can describe the node, but it goes only into one profile of the target.
            gone.remove(entry.object);
            notes.addAll(texts(difference.notes()));
            gone.keySet().forEach(node -> removed.computeIfAbsent(node, object -> item(object, difference.before().values().stream().flatMap(Set::stream).toList())));
            // The other profiles of the target can have values for these objects, for example a power.
            difference.after().forEach((graph, statements) -> statements.removeIf(t -> gone.containsKey(t.getSubject())));
            if (isWanted) {
                examineResult(difference, entry.object, boundary, Part.Kind.GRID);
                gone.keySet().forEach(node -> this.gone.add(node.toString()));
                take(difference);
                difference.after().forEach((graph, statements) -> statements.stream().filter(t -> gone.containsKey(t.getObject())).forEach(t -> links.add(open(t, graph, removed))));
            }
        });
        entry.removes = removed.values().stream().sorted(Comparator.comparing(MovePreview.Item::type).thenComparing(MovePreview.Item::object)).toList();
        entry.notes = List.copyOf(notes);
    }

    private OpenLink open(Triple link, Node graph, Map<Node, MovePreview.Item> removed) {
        var item = data.item(link.getSubject());
        return new OpenLink(item.object(), item.type(), item.name(), null, link.getPredicate().toString(), link.getObject().toString(), removed.get(link.getObject()).name(), graph.toString());
    }

    private static MovePreview.Item item(Node node, Collection<Triple> statements) {
        var own = statements.stream().filter(t -> t.getSubject().equals(node)).toList();
        return new MovePreview.Item(node.toString(), MovePlan.text(own.stream().filter(t -> t.getPredicate().equals(TYPE)).map(Triple::getObject).findFirst().orElse(null)), name(own), null);
    }

    private static String name(Collection<Triple> statements) {
        return statements.stream().filter(t -> Inputs.isName(t.getPredicate()) && t.getObject().isLiteral()).map(t -> t.getObject().getLiteralLexicalForm()).findFirst().orElse(null);
    }

    /** Execute an update for each time. There can be some thousand times, thus the results are not in memory together. */
    private void execute(UpdateRequest template, Node node, Boundary boundary, String option, Consumer<Difference> action) {
        var graphs = BorderTemplate.graphs(template);
        var constants = new HashMap<Var, Node>();
        constants.put(Var.alloc("node"), node);
        constants.put(Var.alloc("option"), NodeFactory.createLiteralString(option));
        constants.put(Var.alloc("from"), NodeFactory.createLiteralString(request.from().mas()));
        constants.put(Var.alloc("to"), NodeFactory.createLiteralString(request.to().mas()));
        constants.put(Var.alloc("work"), WORK);
        constants.put(Var.alloc("notes"), NOTES);
        constants.put(Var.alloc("shared"), SHARED);
        var others = shared.computeIfAbsent(boundary, b -> BorderOffer.shared(b, request, scope.inputs().values(), access::canRead, data.budget()));
        // The preview and the move must give the same identifiers.
        BorderTemplate.variables(template, BorderTemplate.NEW).forEach((variable, name) -> constants.put(variable, newObject(data.commit(), node, name)));
        for (var at : scope.at()) {
            var sources = at.sources().stream().filter(item -> access.canRead(item.part().model())).collect(Collectors.groupingBy(item -> item.part().profile()));
            int number = sources.values().stream().mapToInt(List::size).max().orElse(0);
            for (int i = 0; i < number; i++) {
                var names = new HashMap<String, Node>();
                int variant = i;
                sources.forEach((profile, all) -> names.put("from_" + profile, all.get(Math.min(variant, all.size() - 1)).part().model()));
                at.targets().forEach(item -> names.put("to_" + item.part().profile(), item.part().model()));
                sources.forEach((profile, all) -> scope.pairs().get(all.get(Math.min(variant, all.size() - 1))).stream().findFirst().ifPresent(part -> names.put("to_" + profile, part.model())));
                at.borders().stream().filter(item -> boundary.place().contains(item.part())).forEach(item -> names.put("boundary_" + BorderOffer.profile(item.part()), item.part().model()));
                boundary.patterns().stream().map(boundary::created).forEach(part -> {
                    names.put("boundary_" + BorderOffer.profile(part), part.model());
                    made.add(part);
                });
                names.values().removeIf(graph -> !scope.inputs().containsKey(graph) && !changes.changes().graphs().containsKey(graph) && !made.contains(Part.of(graph).orElseThrow()));
                action.accept(execute(template, graphs, constants, names, others, at));
            }
        }
    }

    static Node newObject(UUID commit, Node object, String name) {
        return NodeFactory.createURI("urn:uuid:" + UUID.nameUUIDFromBytes((commit + " " + object + " " + name).getBytes(StandardCharsets.UTF_8)));
    }

    private Difference execute(UpdateRequest template, Map<Var, List<String>> graphs, Map<Var, Node> constants, Map<String, Node> names, Set<Node> others, Scope.At at) {
        // One thread uses this dataset, thus it needs no transaction.
        var dataset = DatasetGraphFactory.create();
        var parameters = new HashMap<>(constants);
        var before = new LinkedHashMap<Node, Set<Triple>>();
        // All profiles of the target are there, because a removed object can have values in each of them.
        names.forEach((role, graph) -> {
            var statements = base(role, graph);
            before.put(graph, statements);
            statements.forEach(t -> dataset.add(Quad.create(graph, t)));
        });
        others.forEach(node -> dataset.add(Quad.create(SHARED, node, TYPE, RDFS.Resource.asNode())));
        graphs.forEach((variable, role) -> {
            var name = String.join("_", role);
            var graph = names.getOrDefault(name, NodeFactory.createURI(ABSENT + name));
            parameters.put(variable, graph);
            if (role.getFirst().equals("result")) {
                result(at, role.getLast()).forEach(t -> dataset.add(Quad.create(graph, t)));
            }
        });
        UpdateExec.dataset(dataset).update(UpdateTransformOps.transform(template, parameters)).build().execute();
        var after = new LinkedHashMap<Node, Set<Triple>>();
        before.keySet().forEach(graph -> after.put(graph, statements(dataset, graph)));
        return new Difference(before, after, statements(dataset, NOTES));
    }

    private static Set<Triple> statements(DatasetGraph dataset, Node graph) {
        var result = new LinkedHashSet<Triple>();
        dataset.find(graph, Node.ANY, Node.ANY, Node.ANY).forEachRemaining(quad -> result.add(quad.asTriple()));
        return result;
    }

    // The result

    private Map<Node, Created> created(Difference difference, Node node, Boundary boundary) {
        var graphs = difference.after().keySet().stream().filter(graph -> !difference.added(graph).isEmpty()).toList();
        var missing = difference.missing(true).keySet();
        var result = new LinkedHashMap<Node, Created>();
        for (var graph : graphs) {
            var part = Part.of(graph).orElseThrow();
            var mas = part.kind() == Part.Kind.BOUNDARY ? boundary.mas() : request.from().contains(part) ? request.from().mas() : request.to().mas();
            difference.added(graph).stream().filter(t -> !t.getSubject().equals(node)).sorted(Comparator.comparing((Triple t) -> t.getSubject().toString()))
                    .collect(Collectors.groupingBy(Triple::getSubject, LinkedHashMap::new, Collectors.toList())).forEach((subject, own) -> {
                var type = own.stream().filter(t -> t.getPredicate().equals(TYPE)).map(Triple::getObject).findFirst().orElse(null);
                if (type == null) {
                    return;
                }
                var values = own.stream().filter(t -> !t.getPredicate().equals(TYPE)).sorted(Comparator.comparing(t -> t.getPredicate().toString()))
                        .map(t -> new CreatedValue(part.profile(), t.getPredicate().toString(), text(t.getObject()), t.getObject().isURI() ? nameOf(t.getObject(), difference) : null)).toList();
                result.merge(subject, new Created(subject.toString(), type.toString(), name(own), mas, !missing.contains(subject), values), (one, other) -> new Created(one.object(), one.type(),
                        one.name() == null ? other.name() : one.name(), one.mas(), one.isCopy(), Stream.concat(one.values().stream(), other.values().stream()).toList()));
            });
        }
        return result;
    }

    private static String text(Node value) {
        return value.isLiteral() ? value.getLiteralLexicalForm() : value.toString();
    }

    private String nameOf(Node node, Difference difference) {
        return difference.after().values().stream().flatMap(Set::stream).filter(t -> t.getSubject().equals(node) && Inputs.isName(t.getPredicate())).map(t -> text(t.getObject())).findFirst()
                .orElseGet(() -> {
                    data.load(Set.of(node));
                    return data.item(node).name();
                });
    }

    /** The node and the copies of its containers keep all their values. The profile of the boundary must permit them. */
    // [impl->dsn~move-schemas~3]
    private void examine(Difference difference, Node node, Boundary boundary, Map<Node, Created> created) {
        var copies = created.values().stream().filter(Created::isCopy).map(Created::object).collect(Collectors.toSet());
        difference.after().keySet().stream().filter(graph -> Part.of(graph).orElseThrow().kind() == Part.Kind.BOUNDARY).forEach(graph -> {
            var known = difference.before().get(graph).stream().flatMap(t -> t.getPredicate().equals(TYPE) ? Stream.of(t.getObject()) : Stream.of(t.getPredicate())).collect(Collectors.toSet());
            var permitted = data.permitted().apply(boundary.isNew() ? boundary.patterns().stream().filter(pattern -> boundary.created(pattern).model().equals(graph)).findFirst().orElseThrow() : scope.inputs().get(graph));
            var absent = difference.added(graph).stream().filter(t -> t.getSubject().equals(node) || copies.contains(t.getSubject()))
                    // The second profile of a boundary, for example TPBD, only adds values to the node.
                    .filter(t -> !(t.getSubject().equals(node) && t.getPredicate().equals(TYPE) && data.ownership().role(permitted, t.getObject()) == Ownership.Role.DESCRIBES))
                    .filter(t -> !known.contains(t.getPredicate().equals(TYPE) ? t.getObject() : t.getPredicate())).map(t -> Moves.name(t, permitted, data.ownership())).filter(Objects::nonNull)
                    .distinct().sorted().toList();
            if (!absent.isEmpty()) {
                plan.problems().add(new MovePreview.Problem(MovePreview.ProblemKind.PROFILE, "The profile " + String.join(", ", permitted) + " of the boundary does not contain "
                        + String.join(", ", absent) + ".", graph.toString(), null, absent));
            }
        });
    }

    private static boolean isIn(Map<Node, Set<Triple>> graphs, Node node, Part.Kind kind) {
        return graphs.entrySet().stream().filter(item -> Part.of(item.getKey()).orElseThrow().kind() == kind).flatMap(item -> item.getValue().stream())
                .anyMatch(t -> t.getSubject().equals(node) && t.getPredicate().equals(TYPE));
    }

    /**
     * An error in a template of an operator gives no error in SPARQL. Without this test, the point is not in the boundary, or an object gets two values for one property.
     *
     * @param kind the kind of the data that must contain the node
     */
    // [impl->dsn~move-border-templates~2]
    private void examineResult(Difference difference, Node node, Boundary boundary, Part.Kind kind) {
        var title = boundary.template().title();
        if (!isIn(difference.after(), node, kind)) {
            plan.problems().add(new MovePreview.Problem(MovePreview.ProblemKind.TEMPLATE, "The template " + title + " does not bring the node " + node + " to its new place.", null, null, List.of(title)));
        }
        difference.after().forEach((graph, statements) -> {
            var changed = difference.added(graph).stream().filter(t -> !t.getPredicate().equals(TYPE) && data.ownership().hasOneValue(t.getPredicate())).map(t -> List.of(t.getSubject(), t.getPredicate()))
                    .collect(Collectors.toSet());
            statements.stream().filter(t -> changed.contains(List.of(t.getSubject(), t.getPredicate()))).collect(Collectors.groupingBy(t -> List.of(t.getSubject(), t.getPredicate()), Collectors.counting()))
                    .entrySet().stream().filter(item -> item.getValue() > 1).map(item -> item.getKey().getFirst() + " " + item.getKey().getLast()).sorted().findFirst().ifPresent(example -> plan.problems()
                            .add(new MovePreview.Problem(MovePreview.ProblemKind.TEMPLATE, "The template " + title + " gives more than one value to a property that can have only one. Example: " + example + ".",
                                    graph.toString(), null, List.of(title))));
        });
    }

    private void take(Difference difference) {
        difference.after().forEach((graph, statements) -> {
            var part = Part.of(graph).orElseThrow();
            var known = written.computeIfAbsent(graph, g -> new HashSet<>());
            var before = difference.before().get(graph).stream().map(Triple::getSubject).collect(Collectors.toSet());
            var after = statements.stream().map(Triple::getSubject).collect(Collectors.toSet());
            var next = new HashSet<List<Node>>();
            difference.added(graph).forEach(t -> {
                // Two times with different results can use the same graph. Then the first one applies.
                if (known.contains(List.of(t.getSubject(), t.getPredicate())) && !data.ownership().hasManyValues(t.getPredicate()) && !t.getPredicate().equals(TYPE)) {
                    return;
                }
                next.add(List.of(t.getSubject(), t.getPredicate()));
                added.computeIfAbsent(graph, g -> new LinkedHashSet<>()).add(t);
                changes.need(graph, before.contains(t.getSubject()) ? Operation.UPDATE : Operation.CREATE);
            });
            known.addAll(next);
            difference.deleted(graph).forEach(t -> {
                deleted.computeIfAbsent(graph, g -> new LinkedHashSet<>()).add(t);
                changes.need(graph, after.contains(t.getSubject()) ? Operation.UPDATE : Operation.DELETE);
            });
            if (part.kind() == Part.Kind.BOUNDARY && !difference.added(graph).isEmpty()) {
                difference.after().forEach((other, all) -> {
                    var user = Part.of(other).orElseThrow();
                    var points = difference.added(graph).stream().map(Triple::getSubject).collect(Collectors.toSet());
                    if (user.kind() == Part.Kind.GRID && all.stream().anyMatch(t -> points.contains(t.getObject()))) {
                        users.computeIfAbsent(user, p -> new LinkedHashSet<>()).add(part);
                    }
                });
            }
        });
    }

    private void write() {
        added.forEach((graph, statements) -> {
            var change = changes.changes().in(graph);
            var known = stored.getOrDefault(graph, Set.of());
            statements.forEach(t -> {
                if (known.contains(t)) {
                    change.deletions().remove(t);
                } else {
                    change.add(t);
                }
            });
            changes.need(graph, Operation.READ);
        });
        deleted.forEach((graph, statements) -> {
            var change = changes.changes().in(graph);
            var known = stored.getOrDefault(graph, Set.of());
            statements.forEach(t -> {
                if (known.contains(t)) {
                    change.delete(t);
                } else {
                    change.additions().remove(t);
                }
            });
        });
        plan.borders().values().stream().map(BorderOffer.Decision::boundary).filter(Boundary::isNew).distinct().forEach(boundary -> boundary.patterns().stream()
                .filter(pattern -> added.containsKey(boundary.created(pattern).model())).forEach(pattern -> describe(boundary, pattern)));
        users.forEach((user, boundaries) -> boundaries.forEach(boundary -> changes.useBoundary(user, boundary)));
    }

    /** The information of a new boundary. It has the profile and the time of the boundary that is the pattern. */
    private void describe(Boundary boundary, WorkingData pattern) {
        var part = boundary.created(pattern);
        var form = pattern.form();
        var info = changes.changes().in(part.info());
        pattern.newHeader(part.model()).find(part.model(), Node.ANY, Node.ANY).forEach(t -> {
            if (Set.of(RDF.type.asNode(), ModelHeaders.PROFILE, DCTerms.conformsTo.asNode(), CimHeaderForm.PREDICATE_KEYWORD).contains(t.getPredicate())) {
                info.add(t);
            } else if (t.getPredicate().equals(form.identity())) {
                info.add(Triple.create(t.getSubject(), t.getPredicate(), t.getObject().isURI() ? NodeFactory.createURI(boundary.mas()) : NodeFactory.createLiteralString(boundary.mas())));
            }
        });
        Stream.of(form.start(), form.end()).filter(Objects::nonNull).distinct()
                .forEach(property -> pattern.info().find(pattern.part().model(), property, Node.ANY).forEach(t -> info.add(Triple.create(part.model(), property, t.getObject()))));
        // The boundary needs the same common data, for example the regions of the lines.
        pattern.links().stream().filter(link -> link.part().kind() == Part.Kind.COMMON).forEach(link -> info.add(Triple.create(part.model(), WorkingData.USES, link.node())));
        // The second file of a boundary uses the first one.
        boundary.patterns().stream().filter(other -> pattern.links().stream().anyMatch(link -> link.part().series().equals(other.part().series())))
                .forEach(other -> info.add(Triple.create(part.model(), WorkingData.USES, boundary.created(other).model())));
    }
}
