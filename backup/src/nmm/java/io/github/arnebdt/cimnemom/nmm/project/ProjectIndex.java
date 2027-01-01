package io.github.arnebdt.cimnemom.nmm.project;

import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.project.Finding.Kind;
import io.github.arnebdt.cimnemom.version.Changes;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.function.Predicate;
import org.apache.jena.graph.Node;
import org.apache.jena.vocabulary.RDF;

/**
 * What a project changes. Two projects need a comparison only if their indexes have an entry in common.
 *
 * @param objects the changed objects. The key contains the authority and the profile.
 * @param uses    the new references of the project, for each object that they refer to
 * @param graphs  the graphs that the project makes or deletes as a unit
 */
// [impl->dsn~project-comparison~1]
record ProjectIndex(Map<Key, ObjectChange> objects, Map<Node, List<Use>> uses, Set<Node> graphs) {

    static final ProjectIndex EMPTY = new ProjectIndex(Map.of(), Map.of(), Set.of());
    private static final Node TYPE = RDF.type.asNode();

    record Key(String series, Node object) {
    }

    /** @param values the new values of each changed property */
    record ObjectChange(Node graph, boolean isDeleted, Map<Node, Set<Node>> values) {
    }

    record Use(Node graph, Node subject, Node predicate) {
    }

    /** @param isWhole tells if the project makes or deletes the data as a unit */
    static ProjectIndex of(Changes changes, Predicate<Part> isWhole) {
        var index = new ProjectIndex(new HashMap<>(), new HashMap<>(), new HashSet<>());
        changes.graphs().forEach((graph, change) -> {
            var part = Part.of(graph).orElse(null);
            if (change.isEmpty() || part != null && !graph.equals(part.model())) {
                return;
            }
            if (part == null || isWhole.test(part)) {
                index.graphs().add(graph);
                return;
            }
            var removed = new HashSet<Node>();
            change.deletions().forEach(t -> {
                index.change(part, t.getSubject(), graph).values().computeIfAbsent(t.getPredicate(), p -> new HashSet<>());
                if (t.getPredicate().equals(TYPE)) {
                    removed.add(t.getSubject());
                }
            });
            change.additions().forEach(t -> {
                index.change(part, t.getSubject(), graph).values().computeIfAbsent(t.getPredicate(), p -> new HashSet<>()).add(t.getObject());
                if (t.getPredicate().equals(TYPE)) {
                    removed.remove(t.getSubject());
                } else if (t.getObject().isURI()) {
                    index.uses().computeIfAbsent(t.getObject(), o -> new ArrayList<>()).add(new Use(graph, t.getSubject(), t.getPredicate()));
                }
            });
            removed.forEach(object -> index.objects().computeIfPresent(new Key(part.series(), object), (key, old) -> new ObjectChange(graph, true, old.values())));
        });
        return index;
    }

    private ObjectChange change(Part part, Node object, Node graph) {
        return objects.computeIfAbsent(new Key(part.series(), object), key -> new ObjectChange(graph, false, new HashMap<>()));
    }

    /** The changes of one project together with its identifier. */
    record Entry(UUID project, ProjectIndex index) {
    }

    /**
     * Compare one project with all others.
     *
     * @param isRelated tells if one project is the parent of the other one. Then its changes are not a conflict.
     */
    static List<Finding> compare(Entry one, List<Entry> all, BiPredicate<UUID, UUID> isRelated) {
        var findings = new ArrayList<Finding>();
        for (var other : all) {
            if (!other.project().equals(one.project()) && !isRelated.test(one.project(), other.project())) {
                one.index().compare(other.index(), other.project(), findings);
            }
        }
        return findings;
    }

    private void compare(ProjectIndex other, UUID project, List<Finding> findings) {
        graphs.stream().filter(other.graphs::contains).forEach(graph -> findings.add(Finding.ofGraph(Kind.OTHER_GRAPH, graph, project)));
        boolean isSmaller = objects.size() <= other.objects.size();
        (isSmaller ? this : other).objects.keySet().forEach(key -> {
            var mine = objects.get(key);
            var theirs = other.objects.get(key);
            if (mine != null && theirs != null) {
                compare(key.object(), mine, theirs, project, findings);
            }
        });
        // One project deletes what the other one starts to use.
        findUses(this, other, true, project, findings);
        findUses(other, this, false, project, findings);
    }

    private static void compare(Node object, ObjectChange mine, ObjectChange theirs, UUID project, List<Finding> findings) {
        if (mine.isDeleted() && theirs.isDeleted()) {
            return;
        }
        if (mine.isDeleted() || theirs.isDeleted()) {
            findings.add(Finding.ofObject(mine.isDeleted() ? Kind.OTHER_USES : Kind.OTHER_DELETES, mine.graph(), object, TYPE, null, null, project));
            return;
        }
        boolean isEqual = true;
        boolean isConflict = false;
        for (var predicate : mine.values().keySet()) {
            var own = mine.values().get(predicate);
            var other = theirs.values().get(predicate);
            boolean isSame = other != null && isSame(own, other);
            isEqual &= isSame;
            if (other != null && !isSame) {
                isConflict = true;
                findings.add(Finding.ofObject(Kind.OTHER_VALUE, mine.graph(), object, predicate, own, other, project));
            }
        }
        if (!isConflict && !(isEqual && mine.values().size() == theirs.values().size())) {
            findings.add(Finding.ofObject(Kind.SAME_OBJECT, mine.graph(), object, null, null, null, project));
        }
    }

    /** The planning tools of two projects can write a number in different forms. */
    private static boolean isSame(Set<Node> one, Set<Node> other) {
        return one.equals(other) || one.size() == other.size() && one.stream().allMatch(value -> other.contains(value) || value.isLiteral() && other.stream().anyMatch(value::sameValueAs));
    }

    private static void findUses(ProjectIndex deleting, ProjectIndex using, boolean isMine, UUID project, List<Finding> findings) {
        deleting.objects.forEach((key, change) -> {
            if (change.isDeleted()) {
                for (var use : using.uses.getOrDefault(key.object(), List.of())) {
                    var user = List.of(use.subject());
                    findings.add(Finding.ofObject(isMine ? Kind.OTHER_USES : Kind.OTHER_DELETES, isMine ? change.graph() : use.graph(), key.object(), use.predicate(),
                            isMine ? null : user, isMine ? user : null, project));
                }
            }
        });
    }

    /** Test if the project changes one of the objects. */
    boolean contains(Set<String> wanted, Predicate<Node> canRead) {
        return objects.entrySet().stream().anyMatch(entry -> wanted.contains(entry.getKey().object().toString()) && canRead.test(entry.getValue().graph()));
    }
}
