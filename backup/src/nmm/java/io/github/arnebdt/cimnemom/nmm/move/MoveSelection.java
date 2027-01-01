package io.github.arnebdt.cimnemom.nmm.move;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;

/** The objects of a move: the selected objects, their parts, and the objects that only these objects use. */
// [impl->dsn~move-content~2]
final class MoveSelection {

    private final Inputs source;
    private final Ownership ownership;
    private final int maximum;
    /** The objects that move alone. */
    private final Set<Node> single = new LinkedHashSet<>();
    /** The other objects, and the selected object to which each of them belongs. */
    private final Map<Node, Node> complete = new LinkedHashMap<>();
    private final Set<Node> without;
    private final Set<Node> central;
    /** The objects of other profiles that belong to a moved object, but that also refer to an object that stays. */
    private final Set<Node> undecided = new HashSet<>();

    /**
     * @param selected the selected objects, and if their parts move also
     * @param without  the objects that stay
     * @param central  the classes of objects that describe the complete grid, for example its control area. They only move if the user selects them.
     */
    MoveSelection(Inputs source, Ownership ownership, Map<Node, Boolean> selected, Set<Node> without, Set<Node> central, int maximum) {
        this.source = source;
        this.ownership = ownership;
        this.without = without;
        this.central = central;
        this.maximum = maximum;
        selected.forEach((node, hasParts) -> {
            if (without.contains(node)) {
                return;
            }
            if (hasParts) {
                complete.put(node, node);
            } else {
                single.add(node);
            }
        });
        source.load(selected.keySet());
        Collection<Node> added = complete.keySet();
        while (!added.isEmpty()) {
            source.collect(added, complete, this::staysOut, maximum);
            added = addShared();
            if (added.isEmpty()) {
                added = addOtherProfiles();
            }
        }
        Inputs.requireSize(complete.size() + single.size(), maximum);
    }

    private boolean staysOut(Node node) {
        return without.contains(node) || single.contains(node);
    }

    boolean contains(Node node) {
        return complete.containsKey(node) || single.contains(node);
    }

    /** All objects of the move. The selected objects come first. */
    Set<Node> objects() {
        var result = new LinkedHashSet<>(single);
        result.addAll(complete.keySet());
        return result;
    }

    boolean isUndecided(Node node) {
        return undecided.contains(node);
    }

    /** The objects that move without their parts. */
    Set<Node> single() {
        return single;
    }

    /** The objects that the moved objects belong to. */
    Set<Node> owners() {
        return source.owners(complete.keySet()).values().stream().flatMap(found -> found.objects().stream()).collect(Collectors.toSet());
    }

    /** Add the objects that only moved objects use, for example the table of a tap changer. */
    private Collection<Node> addShared() {
        var owners = owners();
        var known = new HashMap<Node, Integer>();
        complete.keySet().stream().flatMap(node -> source.own(node).stream()).map(Triple::getObject)
                .filter(node -> source.contains(node) && !contains(node) && !without.contains(node) && !central.contains(source.type(node))).forEach(node -> known.merge(node, 1, Integer::sum));
        known.replaceAll((node, number) -> number + 1);
        var foreign = source.firstUses(known).stream().filter(t -> !complete.containsKey(t.getSubject())).collect(Collectors.groupingBy(Triple::getObject,
                Collectors.mapping(Triple::getSubject, Collectors.toSet())));
        var owned = source.owners(foreign.values().stream().flatMap(Set::stream).collect(Collectors.toSet()));
        // An owner of a moved object has other parts also, for example a region with its substations.
        var candidates = known.keySet().stream().filter(node -> !foreign.containsKey(node)
                || !owners.contains(node) && foreign.get(node).stream().allMatch(user -> owned.get(user).isIn(Set.of(node)))).toList();
        // Read the parts of all candidates together. Many small queries need much more time.
        source.collect(candidates, candidates.stream().collect(Collectors.toMap(Function.identity(), Function.identity(), (one, other) -> one, HashMap::new)), this::staysOut, maximum);
        var added = new ArrayList<Node>();
        for (var node : candidates) {
            if (complete.containsKey(node)) {
                continue;
            }
            var parts = new LinkedHashMap<>(Map.of(node, node));
            source.collect(List.of(node), parts, this::staysOut, maximum);
            if (isOnlyUsedHere(parts.keySet()) && needsNothing(parts.keySet())) {
                parts.forEach(complete::putIfAbsent);
                added.addAll(parts.keySet());
            }
        }
        return added;
    }

    private boolean isOnlyUsedHere(Set<Node> parts) {
        var users = source.uses(parts).stream().filter(use -> !complete.containsKey(use.link().getSubject()) && !parts.contains(use.link().getSubject())).toList();
        source.load(users.stream().map(use -> use.link().getSubject()).toList());
        return users.stream().noneMatch(use -> source.isSameProfile(use.link().getSubject(), use.link().getObject()));
    }

    /** Test if some objects need no object that stays. */
    private boolean needsNothing(Set<Node> parts) {
        return source.owners(parts).entrySet().stream().allMatch(entry -> (entry.getValue().rule() != Ownership.Rule.SETTING || entry.getValue().objects().stream().allMatch(node -> isIn(node, parts)))
                && source.own(entry.getKey()).stream().filter(t -> ownership.isNecessary(t.getPredicate()) && source.contains(t.getObject())).allMatch(t -> isIn(t.getObject(), parts)));
    }

    private boolean isIn(Node node, Set<Node> parts) {
        return contains(node) || parts.contains(node);
    }

    /** Add the objects of other profiles that belong to a moved object, if they refer to no object that stays. */
    private Collection<Node> addOtherProfiles() {
        var users = source.uses(complete.keySet()).stream().map(use -> use.link().getSubject()).filter(node -> !contains(node) && !without.contains(node)).collect(Collectors.toSet());
        var found = new HashSet<Node>();
        source.owners(users).forEach((node, owners) -> {
            if (owners.isIn(complete.keySet())) {
                found.add(node);
            }
        });
        undecided.clear();
        undecided.addAll(found);
        boolean isChanged = true;
        while (isChanged) {
            isChanged = found.removeIf(node -> source.own(node).stream().map(Triple::getObject).anyMatch(other -> source.contains(other) && !isIn(other, found)));
        }
        undecided.removeAll(found);
        found.forEach(node -> complete.put(node, node));
        return found;
    }
}
