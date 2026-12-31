package io.github.arnebdt.cimnemom.nmm.move;

import io.github.arnebdt.cimnemom.nmm.config.MoveLimits;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.move.Inputs.Use;
import io.github.arnebdt.cimnemom.nmm.move.Inputs.Users;
import io.github.arnebdt.cimnemom.nmm.move.MovePreview.AlsoIn;
import io.github.arnebdt.cimnemom.nmm.move.MovePreview.Border;
import io.github.arnebdt.cimnemom.nmm.move.MovePreview.Item;
import io.github.arnebdt.cimnemom.nmm.move.MovePreview.OpenLink;
import io.github.arnebdt.cimnemom.nmm.move.MovePreview.Problem;
import io.github.arnebdt.cimnemom.nmm.move.MovePreview.ProblemKind;
import io.github.arnebdt.cimnemom.nmm.move.MovePreview.QuestionKind;
import io.github.arnebdt.cimnemom.nmm.move.MoveRequest.Choice;
import io.github.arnebdt.cimnemom.nmm.move.Questions.Key;
import io.github.arnebdt.cimnemom.nmm.store.ObjectReader;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;

/**
 * Finds the objects of a move and all links that cross the new border.
 *
 * <p>An answer can add objects or take them out. The plan then starts again with the new selection, until nothing changes.
 */
// [impl->dsn~move-links~3]
final class MovePlan {

    private static final Node TYPE = Inputs.TYPE;

    /**
     * What the plan reads. The user can read all of it, except the hidden data.
     *
     * @param others  the data of all other places
     * @param targets the graphs of the target for each profile of the source, also the ones that do not exist now
     */
    record Data(Budget budget, Ownership ownership, Inputs source, Inputs target, Inputs others, Set<Node> hiddenSource, Set<Node> hiddenOthers, Map<String, Set<Node>> targets) {

        /** The class and the name of any object that the user can read. */
        Item item(Node node) {
            return Stream.of(source, target, others).filter(inputs -> inputs.contains(node)).findFirst().orElse(source).item(node);
        }

        /** Read objects for {@link #item}. */
        void load(Collection<Node> nodes) {
            Stream.of(source, target, others).forEach(inputs -> inputs.load(nodes));
        }
    }

    /**
     * The links that the user leaves open.
     *
     * @param count the number of all links. The list contains only some of them if an object has very many users.
     */
    record OpenLinks(List<OpenLink> links, int count) {
    }

    private final MoveRequest request;
    private final Data data;
    private final Inputs source;
    private final Inputs target;
    private final MoveLimits limits;
    private final Questions questions;
    private final Map<Node, Boolean> selected = new LinkedHashMap<>();
    private final Set<Node> without;
    private MoveSelection selection;
    /** The graphs outside of the source that contain an object */
    private final Map<Node, Set<Node>> places = new HashMap<>();
    /** The graphs that the moved statements of each profile need */
    private final Map<String, Set<Node>> needed = new HashMap<>();
    /** The profiles of the source that need the target, because an object that stays refers to a moved object */
    private final Set<String> needingTarget = new HashSet<>();
    private final Set<Triple> broken = new LinkedHashSet<>();
    private final List<AlsoIn> alsoIn = new ArrayList<>();
    /** Some of the links from the data of other places */
    private final List<OpenLink> foreign = new ArrayList<>();
    private final Map<String, Map<Node, Map<Node, Node>>> replacements = new HashMap<>();
    private final List<Problem> problems = new ArrayList<>();
    private boolean isLimited;

    MovePlan(MoveRequest request, Data data, MoveLimits limits) {
        this.request = request;
        this.data = data;
        this.source = data.source();
        this.target = data.target();
        this.limits = limits;
        this.questions = new Questions(request.answers());
        this.without = request.without().stream().map(MoveRequest::node).collect(Collectors.toCollection(HashSet::new));
        request.objects().forEach(item -> selected.put(MoveRequest.node(item.object()), request.to().isGrid() && !Boolean.FALSE.equals(item.parts())));
        source.load(selected.keySet());
        var absent = selected.keySet().stream().filter(node -> !source.contains(node)).toList();
        if (!absent.isEmpty()) {
            throw new VersionException(Code.NOT_FOUND, "The data of " + request.from().mas() + " does not contain " + absent.getFirst() + " at the times of this move"
                    + (absent.size() == 1 ? "." : ", and " + (absent.size() - 1) + " other objects."));
        }
        do {
            questions.clear();
            problems.clear();
            needed.clear();
            needingTarget.clear();
            broken.clear();
            alsoIn.clear();
            isLimited = false;
            selection = new MoveSelection(source, data.ownership(), selected, without, limits.maxObjects());
            if (selection.objects().isEmpty()) {
                throw MoveRequest.invalid("No object moves. The member without contains all selected objects.");
            }
            findLinksOfMoved();
            findLinksToMoved();
            findOtherPlaces();
        } while (useAnswers());
        questions.addDecided();
        findHidden();
        findForeignLinks();
        var graphs = new HashSet<>(target.graphs());
        data.others().graphs().stream().filter(this::isPermitted).forEach(graphs::add);
        var found = new Replacements(data, limits, questions, selection, graphs);
        found.propose();
        var used = found.examine();
        var places = locate(used.values().stream().flatMap(Set::stream).collect(Collectors.toSet()));
        used.forEach((key, nodes) -> nodes.forEach(node -> need(key.profile(), places.get(node).stream().filter(this::isPermitted).toList())));
    }

    private void need(String profile, Collection<Node> graphs) {
        needed.computeIfAbsent(profile, name -> new HashSet<>()).addAll(graphs);
    }

    // The results

    Set<Node> objects() {
        return selection.objects();
    }

    Questions questions() {
        return questions;
    }

    List<Problem> problems() {
        return problems;
    }

    boolean isLimited() {
        return isLimited;
    }

    /** The data of third places that also contains some of the objects. */
    List<AlsoIn> alsoIn() {
        return alsoIn;
    }

    List<OpenLink> broken() {
        return describe(broken);
    }

    /** The graphs that the moved statements of a profile need, for all times. */
    Set<Node> needed(String profile) {
        return needed.getOrDefault(profile, Set.of());
    }

    boolean needsTarget(String profile) {
        return needingTarget.contains(profile);
    }

    /** Test if the statements of a profile about an object move. A boundary and the common data get only the profile that creates the object. */
    boolean moves(Node object, String profile) {
        return request.to().isGrid() || source.homes(object).contains(profile);
    }

    static String text(Node node) {
        return node == null ? null : node.toString();
    }

    // [impl->dsn~move-links~3]
    OpenLinks openLinks() {
        var links = new ArrayList<Triple>();
        int more = 0;
        for (var item : questions.groups().entrySet()) {
            var key = item.getKey();
            var open = item.getValue().entries().values().stream().filter(entry -> questions.choice(key, entry.object) == Choice.OPEN).toList();
            if (key.kind() == QuestionKind.FROM_OTHERS) {
                // The data of many times can contain the same link.
                more += open.stream().collect(Collectors.toMap(entry -> Part.of(entry.object).orElseThrow().series(), Questions.Entry::count, Math::max)).values().stream()
                        .mapToInt(Integer::intValue).sum();
            } else {
                open.forEach(entry -> links.addAll(entry.links));
                more += questions.general(key) == Choice.OPEN ? item.getValue().more : 0;
            }
        }
        var result = new ArrayList<>(describe(links));
        result.addAll(foreign);
        return new OpenLinks(result, links.size() + more);
    }

    private List<OpenLink> describe(Collection<Triple> links) {
        var subjects = links.stream().map(Triple::getSubject).filter(node -> !selection.single().contains(node)).collect(Collectors.toSet());
        var wholes = source.wholes(subjects, node -> false);
        return links.stream().map(link -> {
            var item = source.item(link.getSubject());
            return new OpenLink(item.object(), item.type(), item.name(), source.equipment(link.getSubject(), wholes), link.getPredicate().toString(), link.getObject().toString(),
                    source.name(link.getObject()), null);
        }).toList();
    }

    /** The moved objects of each question. For a part, for example a terminal, it is the complete equipment, if it also moves. */
    Map<Questions.Entry, List<String>> moved() {
        var ends = new HashMap<Questions.Entry, Set<Node>>();
        questions.groups().values().forEach(group -> group.entries().values().forEach(entry -> ends.put(entry, entry.links.stream().flatMap(t -> Stream.of(t.getSubject(), t.getObject()))
                .filter(node -> selection.contains(node) && !node.equals(entry.object)).collect(Collectors.toSet()))));
        var wholes = source.wholes(ends.values().stream().flatMap(Set::stream).filter(node -> !selection.single().contains(node)).collect(Collectors.toSet()), node -> !selection.contains(node));
        var result = new HashMap<Questions.Entry, List<String>>();
        ends.forEach((entry, nodes) -> result.put(entry, nodes.stream().map(node -> wholes.getOrDefault(node, node).toString()).distinct().sorted().toList()));
        return result;
    }

    // Links

    /** Data of one kind can refer to its own place, to common data and, from a grid, to a boundary. */
    static boolean canReferTo(Part.Kind from, Part.Kind to) {
        return to == Part.Kind.COMMON || from == Part.Kind.GRID && to == Part.Kind.BOUNDARY;
    }

    private boolean isTarget(Node graph) {
        return Part.of(graph).filter(request.to()::contains).isPresent();
    }

    private boolean isPermitted(Node graph) {
        return isTarget(graph) || canReferTo(request.to().type(), Part.of(graph).orElseThrow().kind());
    }

    /** Find the graphs of all other places that contain some objects. */
    private Map<Node, Set<Node>> locate(Collection<Node> nodes) {
        var missing = nodes.stream().filter(node -> !places.containsKey(node)).collect(Collectors.toSet());
        missing.forEach(node -> places.put(node, new HashSet<>()));
        var graphs = new HashSet<>(data.others().graphs());
        graphs.addAll(target.graphs());
        data.budget().construct(missing, graphs, "?s ?g ?t", "VALUES ?s { %s } ?s a ?t").forEach(t -> places.get(t.getSubject()).add(t.getPredicate()));
        return places;
    }

    /**
     * Find the links that the move does not write, because the user keeps a different value of the target.
     *
     * @return the object and the property of each link, for each profile
     */
    private Map<String, Set<List<Node>>> findKeptValues() {
        var moved = selection.objects();
        target.load(moved);
        var result = new HashMap<String, Set<List<Node>>>();
        for (var profile : data.targets().keySet()) {
            var different = new HashSet<List<Node>>();
            for (var node : moved) {
                var known = target.statements(node).getOrDefault(profile, List.of());
                if (!known.isEmpty()) {
                    source.statements(node).getOrDefault(profile, List.of()).stream().filter(t -> t.getObject().isURI() && !t.getPredicate().equals(TYPE) && !known.contains(t))
                            .filter(t -> !data.ownership().hasManyValues(t.getPredicate()) && known.stream().anyMatch(other -> other.getPredicate().equals(t.getPredicate())))
                            .filter(t -> questions.decision(new Key(QuestionKind.VALUE, profile, source.type(node), t.getPredicate()), node) != Choice.SOURCE)
                            .forEach(t -> different.add(List.of(node, t.getPredicate())));
                }
            }
            if (!different.isEmpty()) {
                // Without a value in the graph of one time, the move writes the link there.
                var graphs = new HashMap<List<Node>, Set<Node>>();
                data.budget().construct(different.stream().map(List::getFirst).toList(), target.graphs(List.of(profile)), "?s ?p ?g", "VALUES ?s { %s } ?s ?p ?o")
                        .forEach(t -> graphs.computeIfAbsent(List.of(t.getSubject(), t.getPredicate()), place -> new HashSet<>()).add(t.getObject()));
                different.removeIf(place -> !graphs.getOrDefault(place, Set.of()).containsAll(data.targets().get(profile)));
                result.put(profile, different);
            }
        }
        return result;
    }

    private void findLinksOfMoved() {
        var links = new LinkedHashMap<Node, List<Use>>();
        var kept = findKeptValues();
        for (var node : selection.objects()) {
            source.statements(node).forEach((profile, statements) -> statements.stream()
                    .filter(t -> t.getObject().isURI() && !t.getPredicate().equals(TYPE) && !selection.contains(t.getObject()) && !data.ownership().isValue(t.getPredicate()) && moves(node, profile))
                    .filter(t -> !kept.getOrDefault(profile, Set.of()).contains(List.of(node, t.getPredicate())))
                    .forEach(t -> links.computeIfAbsent(t.getObject(), object -> new ArrayList<>()).add(new Use(profile, t))));
        }
        source.load(links.keySet());
        var found = locate(links.keySet());
        var absent = new HashSet<Node>();
        links.forEach((object, uses) -> {
            var permitted = found.get(object).stream().filter(this::isPermitted).toList();
            if (!permitted.isEmpty()) {
                uses.forEach(use -> need(use.profile(), permitted));
            } else if (source.contains(object) && canReferTo(request.to().type(), request.from().type())) {
                uses.forEach(use -> need(use.profile(), source.graphs(source.homes(object))));
            } else if (source.contains(object) || !request.to().isGrid() && !found.get(object).isEmpty()) {
                var choices = new ArrayList<>(List.of(Choice.USE));
                if (source.contains(object)) {
                    choices.add(Choice.MOVE);
                }
                if (request.to().isGrid()) {
                    choices.add(Choice.OPEN);
                }
                uses.forEach(use -> questions.add(new Key(QuestionKind.TO_STAYING, use.profile(), source.type(object), use.link().getPredicate()), object, choices, null)
                        .links.add(use.link()));
            } else if (found.get(object).isEmpty()) {
                absent.add(object);
            }
        });
        // The user must not think that a link is broken if there is only no permission for its target.
        var hidden = data.budget().construct(absent, union(data.hiddenSource(), data.hiddenOthers()), "?s a ?t", "VALUES ?s { %s } ?s a ?t").stream().map(Triple::getSubject)
                .collect(Collectors.toSet());
        isLimited |= !hidden.isEmpty();
        absent.stream().filter(object -> !hidden.contains(object)).flatMap(object -> links.get(object).stream()).filter(use -> data.ownership().isLink(use.link().getPredicate()))
                .forEach(use -> broken.add(use.link()));
    }

    private static Set<Node> union(Set<Node> one, Set<Node> other) {
        var result = new HashSet<>(one);
        result.addAll(other);
        return result;
    }

    private void findLinksToMoved() {
        var moved = selection.objects();
        if (canReferTo(request.from().type(), request.to().type())) {
            // One link is sufficient to know that the source needs the target. For example, very many objects can use a base voltage.
            var known = new HashMap<Node, Integer>();
            moved.forEach(node -> known.put(node, moved.size() + 1));
            source.firstUses(known).stream().filter(t -> !selection.contains(t.getSubject())).forEach(t -> needingTarget.addAll(source.homes(t.getObject())));
            return;
        }
        if (request.from().isGrid()) {
            // First count the users of an object that moves alone, for example of a region or of a type of a limit.
            source.many(selection.single(), limits.maxUsers()).forEach(this::addMany);
        }
        var uses = source.uses(moved).stream().filter(use -> !selection.contains(use.link().getSubject())).toList();
        source.load(uses.stream().map(use -> use.link().getSubject()).toList());
        var byProfile = uses.stream().collect(Collectors.partitioningBy(use -> source.isSameProfile(use.link().getSubject(), use.link().getObject())));
        var own = byProfile.get(true);
        byProfile.get(false).forEach(use -> {
            var user = use.link().getSubject();
            questions.add(new Key(QuestionKind.OTHER_PROFILE, use.profile(), source.type(user), use.link().getPredicate()), user, List.of(Choice.MOVE, Choice.STAY),
                    selection.isUndecided(user) ? null : Choice.STAY).links.add(use.link());
        });
        var wholes = source.wholes(own.stream().map(use -> use.link().getSubject()).collect(Collectors.toSet()), selection::contains);
        var choices = request.from().isGrid() ? List.of(Choice.MOVE, Choice.OPEN) : List.of(Choice.MOVE);
        own.forEach(use -> {
            var whole = wholes.get(use.link().getSubject());
            questions.add(new Key(QuestionKind.FROM_STAYING, use.profile(), source.type(whole), use.link().getPredicate()), whole, choices, null).links.add(use.link());
        });
        findOldBorder(findConnections());
    }

    /** An object with very many users. The user gets some examples and the number of the others. All of them stay. */
    // [impl->dsn~move-limits~2]
    private void addMany(Users users) {
        var type = Triple.create(users.object(), TYPE, users.type());
        int moved = (int) selection.objects().stream().map(node -> source.statements(node).getOrDefault(users.profile(), List.of()))
                .filter(statements -> statements.stream().anyMatch(t -> t.getPredicate().equals(users.property()) && t.getObject().equals(users.object()))
                        && statements.stream().anyMatch(t -> t.getPredicate().equals(TYPE) && t.getObject().equals(type.getObject()))).count();
        int staying = users.count() - moved;
        if (staying > 0) {
            var examples = source.examples(users, limits.maxProposals() + moved).stream().filter(t -> !selection.contains(t.getSubject())).limit(limits.maxProposals()).toList();
            source.load(examples.stream().map(Triple::getSubject).toList());
            var key = new Key(QuestionKind.FROM_STAYING, users.profile(), users.type(), users.property());
            questions.addMore(key, List.of(Choice.OPEN), staying - examples.size());
            examples.forEach(t -> questions.add(key, t.getSubject(), List.of(Choice.OPEN), null).links.add(t));
        }
    }

    /**
     * Find the objects at all ends of the staying equipment that a part connects with a moved object, for example the nodes of a line.
     * A direct link, for example to a load group, is not a connection. The equipment stays, thus the other parts do not count as objects of the move.
     */
    private Map<Questions.Entry, Set<Node>> findConnections() {
        var types = new HashMap<Questions.Entry, Map<Node, Set<Node>>>();
        eachEntry(QuestionKind.FROM_STAYING, (key, entry) -> {
            if (entry.links.stream().noneMatch(t -> t.getSubject().equals(entry.object))) {
                types.put(entry, Map.of(key.property(), entry.links.stream().map(t -> source.type(t.getSubject())).collect(Collectors.toSet())));
            }
        });
        var parts = new HashMap<Node, Set<Node>>();
        source.uses(types.keySet().stream().map(entry -> entry.object).collect(Collectors.toSet()))
                .forEach(use -> parts.computeIfAbsent(use.link().getObject(), node -> new HashSet<>()).add(use.link().getSubject()));
        var owners = source.owners(parts.values().stream().flatMap(Set::stream).collect(Collectors.toSet()));
        var result = new HashMap<Questions.Entry, Set<Node>>();
        types.forEach((entry, wanted) -> {
            var own = parts.getOrDefault(entry.object, Set.of()).stream().filter(part -> owners.get(part).isIn(Set.of(entry.object))).collect(Collectors.toSet());
            if (entry.links.stream().allMatch(t -> own.contains(t.getSubject()))) {
                var ends = wanted.entrySet().stream().flatMap(item -> own.stream().filter(part -> item.getValue().contains(source.type(part))).flatMap(part -> source.own(part).stream())
                        .filter(t -> t.getPredicate().equals(item.getKey()))).map(Triple::getObject).collect(Collectors.toSet());
                entry.isInside = ends.stream().allMatch(selection::contains);
                result.put(entry, ends);
            }
        });
        return result;
    }

    private void eachEntry(QuestionKind kind, BiConsumer<Key, Questions.Entry> action) {
        questions.groups().forEach((key, group) -> {
            if (key.kind() == kind) {
                group.entries().values().forEach(entry -> action.accept(key, entry));
            }
        });
    }

    /** Find equipment that connects a moved object with a boundary that the target also uses. */
    // [impl->dsn~move-old-border~1]
    private void findOldBorder(Map<Questions.Entry, Set<Node>> ends) {
        if (!request.from().isGrid()) {
            return;
        }
        var outside = ends.values().stream().flatMap(Set::stream).filter(node -> !selection.contains(node)).collect(Collectors.toSet());
        var graphs = locate(outside);
        var border = outside.stream().filter(node -> graphs.get(node).stream().anyMatch(graph -> Part.of(graph).orElseThrow().kind() == Part.Kind.BOUNDARY)).collect(Collectors.toSet());
        border.retainAll(target.uses(border).stream().map(use -> use.link().getObject()).collect(Collectors.toSet()));
        if (border.isEmpty()) {
            return;
        }
        var users = source.uses(border).stream().filter(use -> !selection.contains(use.link().getSubject())).toList();
        source.load(users.stream().map(use -> use.link().getSubject()).toList());
        var own = users.stream().filter(use -> source.homes(use.link().getSubject()).contains(use.profile())).toList();
        var wholes = source.wholes(own.stream().map(use -> use.link().getSubject()).collect(Collectors.toSet()), selection::contains);
        ends.forEach((entry, nodes) -> nodes.stream().filter(border::contains).findFirst().ifPresent(node -> entry.border = new Border(node.toString(),
                // The drawing of the boundary point is no equipment. Its diagram stays.
                own.stream().filter(use -> use.link().getObject().equals(node) && source.isSameProfile(use.link().getSubject(), entry.object)).map(use -> wholes.get(use.link().getSubject())).distinct()
                        .filter(other -> !other.equals(entry.object)).map(source::item).sorted(Comparator.comparing(Item::object)).toList())));
    }

    /** Find moved objects that the data of a third place also contains, and other places that refer to the moved objects. */
    private void findOtherPlaces() {
        var moved = selection.objects();
        var found = locate(moved);
        // The new place would be the second grid with the object.
        boolean isNewGrid = !request.from().isGrid() && request.to().isGrid();
        var known = new TreeMap<String, List<Triple>>();
        moved.forEach(node -> {
            var others = found.get(node).stream().filter(graph -> !isTarget(graph) && creates(graph, node)).toList();
            boolean isShared = isNewGrid || others.stream().anyMatch(graph -> kind(graph) != Part.Kind.GRID);
            for (var graph : others) {
                var place = Triple.create(node, TYPE, graph);
                if (isShared) {
                    questions.add(new Key(QuestionKind.SHARED, source.homes(node).getFirst(), source.type(node), null), node, List.of(Choice.MOVE, Choice.STAY), null).links.add(place);
                } else {
                    known.computeIfAbsent(Part.of(graph).orElseThrow().series(), series -> new ArrayList<>()).add(place);
                }
            }
        });
        // Nothing changes for an object that a third grid contains now and after the move. A message is sufficient.
        known.values().forEach(places -> alsoIn.add(new AlsoIn(places.stream().map(t -> t.getObject().toString()).max(Comparator.naturalOrder()).orElseThrow(),
                (int) places.stream().map(Triple::getSubject).distinct().count(), source.item(places.getFirst().getSubject()))));
        if (request.from().isGrid()) {
            return;
        }
        var template = "?g ?p ?o";
        var pattern = "VALUES ?o { %s } ?s ?p ?o";
        var graphs = data.others().graphs().stream().filter(graph -> !canReferTo(kind(graph), request.to().type())).toList();
        data.budget().construct(moved, graphs, template, pattern).forEach(t -> {
            var part = Part.of(t.getSubject()).orElseThrow();
            if (part.kind() == Part.Kind.GRID) {
                questions.add(new Key(QuestionKind.FROM_OTHERS, part.profile(), source.type(t.getObject()), t.getPredicate()), t.getSubject(), List.of(Choice.OPEN), null).links.add(t);
            } else {
                problems.add(new Problem(ProblemKind.USED, "The data " + t.getSubject() + " refers to the object " + t.getObject() + ". A boundary and common data cannot refer to a grid.",
                        t.getSubject().toString(), null, List.of(t.getObject().toString())));
            }
        });
        isLimited |= !data.budget().construct(moved, data.hiddenOthers(), template, pattern).isEmpty();
    }

    private static Part.Kind kind(Node graph) {
        return Part.of(graph).orElseThrow().kind();
    }

    /** Test if a graph of a different place contains the object itself. For example, the SSH of a grid only adds values. */
    private boolean creates(Node graph, Node object) {
        var part = Part.of(graph).orElseThrow();
        return part.kind() != Part.Kind.GRID || data.ownership().role(Set.of(part.profile()), source.type(object)) == Ownership.Role.CREATES;
    }

    /** Count the links from other places, and read some of them. The data of very many objects can use a base voltage. */
    // [impl->dsn~move-links~3]
    private void findForeignLinks() {
        var examples = new ArrayList<Triple>();
        var graphs = new HashMap<Triple, Node>();
        questions.groups().forEach((key, group) -> {
            if (key.kind() != QuestionKind.FROM_OTHERS || !ObjectReader.isSafe(key.property())) {
                return;
            }
            var objects = group.entries().values().stream().flatMap(entry -> entry.links.stream()).map(Triple::getObject).collect(Collectors.toSet());
            var property = "<" + key.property().getURI() + ">";
            data.budget().construct(objects, "CONSTRUCT { ?g " + property + " ?n } { SELECT ?g (COUNT(*) AS ?n) { VALUES ?g { " + ObjectReader.values(group.entries().keySet())
                    + " } GRAPH ?g { VALUES ?o { %s } ?s " + property + " ?o } } GROUP BY ?g }").forEach(t -> group.entries().get(t.getSubject()).count += ((Number) t.getObject().getLiteralValue()).intValue());
            // The newest data of each place is sufficient for the examples.
            var newest = group.entries().keySet().stream().collect(Collectors.toMap(graph -> Part.of(graph).orElseThrow().series(), Function.identity(),
                    (one, other) -> one.toString().compareTo(other.toString()) > 0 ? one : other)).values();
            var open = newest.stream().filter(graph -> questions.choice(key, graph) == Choice.OPEN).toList();
            for (var graph : open) {
                data.budget().construct("CONSTRUCT { ?s " + property + " ?o } { SELECT DISTINCT ?s ?o { VALUES ?o { " + ObjectReader.values(objects) + " } GRAPH <" + graph.getURI() + "> { ?s "
                        + property + " ?o } } LIMIT " + limits.maxProposals() + " }").forEach(t -> {
                            examples.add(t);
                            graphs.put(t, graph);
                        });
            }
        });
        var subjects = examples.stream().map(Triple::getSubject).collect(Collectors.toSet());
        var wholes = data.others().wholes(subjects, node -> false);
        examples.forEach(link -> {
            var item = data.others().item(link.getSubject());
            foreign.add(new OpenLink(item.object(), item.type(), item.name(), data.others().equipment(link.getSubject(), wholes), link.getPredicate().toString(), link.getObject().toString(),
                    source.name(link.getObject()), graphs.get(link).toString()));
        });
    }

    /** @return true if an answer changes the objects of the move */
    private boolean useAnswers() {
        int before = selected.size() + without.size();
        var owners = selection.owners();
        var added = new LinkedHashMap<Node, Boolean>();
        questions.groups().forEach((key, group) -> group.entries().values().forEach(entry -> {
            var choice = questions.choice(key, entry.object);
            if (key.kind() == QuestionKind.SHARED && choice == Choice.STAY) {
                without.add(entry.object);
                questions.decide(key, entry);
            } else if (key.kind() != QuestionKind.SHARED && choice == Choice.MOVE) {
                entry.isRefused = without.contains(entry.object);
                if (entry.isRefused) {
                    return;
                }
                questions.decide(key, entry);
                // A region has very many parts. If only a link to it crosses the border, it moves alone.
                added.put(entry.object, request.to().isGrid() && (key.kind() != QuestionKind.TO_STAYING || !owners.contains(entry.object)));
                if (entry.border != null) {
                    entry.border.with().forEach(item -> added.put(MoveRequest.node(item.object()), true));
                }
            }
        }));
        added.forEach((node, hasParts) -> {
            if (!without.contains(node)) {
                selected.putIfAbsent(node, hasParts);
            }
        });
        return selected.size() + without.size() > before;
    }

    /** The user cannot move an object if some of its data is hidden. Otherwise, a part of the object would stay. */
    // [impl->dsn~move-rights~1]
    private void findHidden() {
        var moved = selection.objects();
        var about = data.budget().construct(moved, data.hiddenSource(), "?s ?p ?s", "VALUES ?s { %s } ?s ?p ?o");
        var links = data.budget().construct(moved, data.hiddenSource(), "?o ?p ?o", "VALUES ?o { %s } ?s ?p ?o");
        if (!about.isEmpty() || !links.isEmpty()) {
            isLimited = true;
        }
        // Only the profile that creates an object goes to a boundary or to the common data. All other data stays, thus it is not a problem.
        if (!about.isEmpty() && request.to().isGrid()) {
            problems.add(new Problem(ProblemKind.HIDDEN, "The source has data about these objects that you cannot read. A person with the permission for all profiles must do this move.", null, null, null));
        }
    }

    /** The objects that replace the objects that stay, for each question. */
    Map<Node, Map<Node, Node>> replacementsByProperty(String profile) {
        return replacements.computeIfAbsent(profile, name -> {
            var result = new HashMap<Node, Map<Node, Node>>();
            eachEntry(QuestionKind.TO_STAYING, (key, entry) -> {
                var use = questions.replacement(key, entry);
                if (use != null && key.profile().equals(profile)) {
                    result.computeIfAbsent(key.property(), property -> new HashMap<>()).put(entry.object, MoveRequest.node(use));
                }
            });
            return result;
        });
    }
}
