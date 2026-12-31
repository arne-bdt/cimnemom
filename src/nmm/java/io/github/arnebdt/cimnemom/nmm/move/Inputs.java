package io.github.arnebdt.cimnemom.nmm.move;

import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.move.MovePreview.Item;
import io.github.arnebdt.cimnemom.nmm.move.Ownership.Owners;
import io.github.arnebdt.cimnemom.nmm.move.Ownership.Role;
import io.github.arnebdt.cimnemom.nmm.store.ObjectReader;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.vocabulary.RDF;

/** The inputs of one authority, one boundary or some common data, for all times of a move. It reads only the objects that somebody asks for. */
final class Inputs {

    static final Node TYPE = RDF.type.asNode();
    private static final String NAME = "#IdentifiedObject.name";

    /** A link from one object to a different one, and the profile that contains it. */
    record Use(String profile, Triple link) {
    }

    /** What the service knows about one object. */
    private record Known(Map<String, List<Triple>> statements, List<String> homes) {
        private static final Known NOTHING = new Known(Map.of(), List.of());
    }

    private final Budget budget;
    private final Ownership ownership;
    /** The names of the graphs for each profile. The times of a move are together here. */
    private final Map<String, List<Node>> graphs = new TreeMap<>();
    private final Map<String, Set<String>> schemas;
    private final Map<Node, Known> objects = new HashMap<>();
    private final Map<Node, Owners> owners = new HashMap<>();
    private final Map<Node, List<Use>> uses = new HashMap<>();
    /** The objects with very many users, and the numbers of these users */
    private final Map<Node, List<Users>> many = new HashMap<>();

    /**
     * The users of an object that has very many of them, for example of a base voltage.
     *
     * @param type  the class of the users
     * @param count the number of the users with this class and this property
     */
    record Users(Node object, String profile, Node type, Node property, int count) {
    }

    /** @param schemas the short names of the profiles in the header, for each profile of the graphs */
    Inputs(Budget budget, Ownership ownership, Collection<WorkingData> data, Map<String, Set<String>> schemas) {
        this.budget = budget;
        this.ownership = ownership;
        this.schemas = schemas;
        data.stream().map(WorkingData::part).filter(part -> ObjectReader.isSafe(part.model()))
                .forEach(part -> graphs.computeIfAbsent(part.profile(), profile -> new ArrayList<>()).add(part.model()));
    }

    /** Read the statements of some objects. */
    void load(Collection<Node> wanted) {
        var missing = wanted.stream().filter(node -> !objects.containsKey(node) && ObjectReader.isSafe(node)).collect(Collectors.toSet());
        if (missing.isEmpty()) {
            return;
        }
        var found = new HashMap<Node, Map<String, List<Triple>>>();
        graphs.forEach((profile, names) -> budget.construct(missing, names, "?s ?p ?o", "VALUES ?s { %s } ?s ?p ?o").stream().distinct()
                .forEach(t -> found.computeIfAbsent(t.getSubject(), s -> new TreeMap<>()).computeIfAbsent(profile, p -> new ArrayList<>()).add(t)));
        for (var node : missing) {
            var statements = found.get(node);
            objects.put(node, statements == null ? Known.NOTHING : new Known(statements, homes(statements)));
        }
    }

    /** The profiles that create an object. Other profiles, for example SSH, only add values to it. */
    private List<String> homes(Map<String, List<Triple>> statements) {
        var roles = new HashMap<String, Role>();
        statements.forEach((profile, triples) -> triples.stream().filter(t -> t.getPredicate().equals(TYPE))
                .map(t -> ownership.role(schemas.getOrDefault(profile, Set.of(profile)), t.getObject())).min(Role::compareTo).ifPresent(role -> roles.put(profile, role)));
        var best = roles.values().stream().min(Role::compareTo).orElse(null);
        return roles.entrySet().stream().filter(entry -> entry.getValue() == best).map(Map.Entry::getKey).sorted().toList();
    }

    private Known known(Node node) {
        return objects.getOrDefault(node, Known.NOTHING);
    }

    /** Test if the data contains an object. The caller must load it before. */
    boolean contains(Node node) {
        return !known(node).homes().isEmpty();
    }

    /** The statements about an object for each profile. */
    Map<String, List<Triple>> statements(Node node) {
        return known(node).statements();
    }

    List<String> homes(Node node) {
        return known(node).homes();
    }

    /** What the creating profiles tell about an object. */
    List<Triple> own(Node node) {
        var known = known(node);
        return known.homes().stream().flatMap(profile -> known.statements().get(profile).stream()).toList();
    }

    Node type(Node node) {
        return own(node).stream().filter(t -> t.getPredicate().equals(TYPE)).map(Triple::getObject).findFirst().orElse(null);
    }

    String name(Node node) {
        return own(node).stream().filter(t -> isName(t.getPredicate())).map(t -> t.getObject().isLiteral() ? t.getObject().getLiteralLexicalForm() : null)
                .findFirst().orElse(null);
    }

    static boolean isName(Node property) {
        return property.toString().endsWith(NAME);
    }

    /** All links to some objects, without the links of an object to itself. */
    List<Use> uses(Collection<Node> targets) {
        var missing = targets.stream().filter(node -> !uses.containsKey(node)).collect(Collectors.toSet());
        missing.forEach(node -> uses.put(node, new ArrayList<>()));
        graphs.forEach((profile, names) -> read(profile, names, missing.stream().filter(node -> many.getOrDefault(node, List.of()).stream().noneMatch(users -> users.profile().equals(profile))).toList())
                .forEach(use -> uses.get(use.link().getObject()).add(use)));
        return targets.stream().distinct().flatMap(node -> uses.get(node).stream()).toList();
    }

    private List<Use> read(String profile, List<Node> names, Collection<Node> targets) {
        return budget.construct(targets, names, "?s ?p ?o", "VALUES ?o { %s } ?s ?p ?o").stream().distinct()
                .filter(t -> t.getSubject().isURI() && !t.getSubject().equals(t.getObject()) && !t.getPredicate().equals(TYPE)).map(t -> new Use(profile, t)).toList();
    }

    /**
     * Find the objects with very many users. For them, {@link #uses} then gives no users of the profile that creates the object.
     *
     * @param maximum an object with more users than this has very many
     */
    // [impl->dsn~move-limits~2]
    List<Users> many(Collection<Node> nodes, int maximum) {
        var wanted = nodes.stream().filter(node -> !uses.containsKey(node) && !many.containsKey(node)).collect(Collectors.toMap(Function.identity(), node -> maximum + 1, (one, other) -> one));
        wanted.keySet().forEach(node -> many.put(node, new ArrayList<>()));
        firstUses(wanted).stream().collect(Collectors.groupingBy(Triple::getObject, Collectors.mapping(Triple::getSubject, Collectors.toSet()))).forEach((node, users) -> {
            if (users.size() > maximum) {
                homes(node).forEach(profile -> budget.construct("CONSTRUCT { ?t ?p ?n } { SELECT ?t ?p (COUNT(DISTINCT ?s) AS ?n) { VALUES ?g { " + ObjectReader.values(graphs.get(profile))
                        + " } GRAPH ?g { ?s ?p <" + node.getURI() + "> ; a ?t } FILTER(?s != <" + node.getURI() + ">) } GROUP BY ?t ?p }")
                        .forEach(t -> many.get(node).add(new Users(node, profile, t.getSubject(), t.getPredicate(), ((Number) t.getObject().getLiteralValue()).intValue()))));
            }
        });
        return nodes.stream().distinct().flatMap(node -> many.getOrDefault(node, List.of()).stream()).toList();
    }

    /** Some of the users of an object with very many users. */
    List<Triple> examples(Users users, int number) {
        return budget.construct("CONSTRUCT { ?s <" + users.property().getURI() + "> <" + users.object().getURI() + "> } { SELECT DISTINCT ?s { VALUES ?g { " + ObjectReader.values(graphs.get(users.profile()))
                + " } GRAPH ?g { ?s <" + users.property().getURI() + "> <" + users.object().getURI() + "> ; a <" + users.type().getURI() + "> } FILTER(?s != <" + users.object().getURI() + ">) } LIMIT " + number + " }");
    }

    /** The first links to each object. Some objects have very many of them, and most questions need only a few. */
    List<Triple> firstUses(Map<Node, Integer> wanted) {
        var found = new ArrayList<Triple>();
        var parts = new HashMap<String, List<String>>();
        wanted.forEach((node, number) -> homes(node).forEach(profile -> parts.computeIfAbsent(profile, p -> new ArrayList<>())
                .add("{ SELECT DISTINCT ?s ?p ?o { VALUES ?o { <" + node.getURI() + "> } VALUES ?g { " + ObjectReader.values(graphs.get(profile)) + " } GRAPH ?g { ?s ?p ?o } } LIMIT " + number + " }")));
        for (var queries : parts.values()) {
            for (int i = 0; i < queries.size(); i += 100) {
                found.addAll(budget.construct("CONSTRUCT { ?s ?p ?o } { " + String.join(" UNION ", queries.subList(i, Math.min(queries.size(), i + 100))) + " }"));
            }
        }
        return found.stream().distinct().filter(t -> t.getSubject().isURI() && !t.getPredicate().equals(TYPE)).toList();
    }

    /** Find the owners of some objects. This also loads the objects and the targets of their links. */
    // [impl->dsn~move-content~1]
    private void prepare(Collection<Node> nodes) {
        load(nodes);
        var missing = nodes.stream().filter(node -> !owners.containsKey(node)).toList();
        load(missing.stream().flatMap(node -> own(node).stream()).filter(t -> !t.getPredicate().equals(TYPE)).map(Triple::getObject).collect(Collectors.toSet()));
        var users = new HashMap<Node, Set<Node>>();
        if (!ownership.opposite().isEmpty()) {
            // The next step needs these links also. Thus there is no smaller query for only some properties.
            uses(missing).stream().filter(use -> ownership.opposite().contains(use.link().getPredicate()))
                    .forEach(use -> users.computeIfAbsent(use.link().getObject(), node -> new HashSet<>()).add(use.link().getSubject()));
        }
        missing.forEach(node -> owners.put(node, ownership.owners(own(node), users.getOrDefault(node, Set.of()), this::contains)));
    }

    /** @return the owners, for all objects of the request */
    Map<Node, Owners> owners(Collection<Node> nodes) {
        prepare(nodes);
        return nodes.stream().distinct().collect(Collectors.toMap(Function.identity(), owners::get));
    }

    /**
     * The objects that can belong to some objects: their users, and the targets of the properties of an owner.
     */
    private Set<Node> candidates(Collection<Node> nodes) {
        load(nodes);
        var found = uses(nodes).stream().map(use -> use.link().getSubject()).collect(Collectors.toCollection(HashSet::new));
        nodes.stream().flatMap(node -> own(node).stream()).filter(t -> ownership.opposite().contains(t.getPredicate())).map(Triple::getObject).forEach(found::add);
        return found;
    }

    /**
     * Collect the parts of some objects, and the parts of the parts.
     *
     * @param start   the new objects in the result
     * @param roots   the result: each part, and the object of the first call to which it belongs. The method adds the parts.
     * @param isOut   tells if an object must not be in the result
     * @param maximum the largest size of the result
     */
    // [impl->dsn~move-content~1]
    void collect(Collection<Node> start, Map<Node, Node> roots, Predicate<Node> isOut, int maximum) {
        var next = new ArrayDeque<Collection<Node>>(List.of(List.copyOf(start)));
        while (!next.isEmpty()) {
            var level = next.pop();
            if (level.isEmpty()) {
                continue;
            }
            var found = candidates(level);
            found.removeIf(node -> roots.containsKey(node) || isOut.test(node));
            var added = new ArrayList<Node>();
            owners(found).forEach((node, all) -> all.objects().stream().filter(roots::containsKey).filter(owner -> isSameProfile(node, owner)).findFirst().ifPresent(owner -> {
                roots.put(node, roots.get(owner));
                added.add(node);
            }));
            requireSize(roots.size(), maximum);
            next.add(added);
        }
    }

    static void requireSize(int size, int maximum) {
        if (size > maximum) {
            // [impl->dsn~move-limits~2]
            throw new VersionException(Code.TOO_LARGE, "This move contains more than " + maximum + " objects. Select fewer objects, or increase the setting nmm.moves.max-objects.");
        }
    }

    /** Test if one profile creates the two objects. */
    boolean isSameProfile(Node one, Node other) {
        return homes(one).stream().anyMatch(homes(other)::contains);
    }

    /**
     * Find the complete equipment of some parts, for example the line of a terminal.
     *
     * @param isEnd tells if the search must not continue to an object
     */
    // [impl->dsn~move-links~3]
    Map<Node, Node> wholes(Collection<Node> parts, Predicate<Node> isEnd) {
        var result = new HashMap<Node, Node>();
        parts.forEach(part -> result.put(part, part));
        var open = new HashSet<>(parts);
        // Incorrect data can contain a circle.
        var seen = new HashMap<Node, Set<Node>>();
        while (!open.isEmpty()) {
            var owners = owners(open.stream().map(result::get).collect(Collectors.toSet()));
            open.removeIf(part -> {
                var found = owners.get(result.get(part));
                var owner = found.objects().size() == 1 ? found.objects().iterator().next() : null;
                // A voltage level is a part of its substation, but it is not a part of equipment. Without this limit, a search ends at the region.
                boolean isWhole = owner == null || ownership.isContainer(type(owner)) || ownership.isContainer(type(result.get(part))) || found.rule() == Ownership.Rule.SETTING || found.rule() == Ownership.Rule.OPTIONAL || isEnd.test(owner)
                        || !isSameProfile(result.get(part), owner) || !seen.computeIfAbsent(part, p -> new HashSet<>()).add(owner);
                if (!isWhole) {
                    result.put(part, owner);
                }
                return isWhole;
            });
        }
        return result;
    }

    Set<Node> graphs() {
        return graphs.values().stream().flatMap(Collection::stream).collect(Collectors.toSet());
    }

    Set<Node> graphs(Collection<String> profiles) {
        return profiles.stream().flatMap(profile -> graphs.getOrDefault(profile, List.of()).stream()).collect(Collectors.toSet());
    }

    /** The class, the name and the profiles of an object. */
    Item item(Node node) {
        var type = type(node);
        return new Item(node.toString(), type == null ? null : type.toString(), name(node), null);
    }

    /** The complete equipment of an object from {@link #wholes}, or null if the object is not a part. */
    Item equipment(Node part, Map<Node, Node> wholes) {
        var whole = wholes.getOrDefault(part, part);
        return whole.equals(part) ? null : item(whole);
    }
}
