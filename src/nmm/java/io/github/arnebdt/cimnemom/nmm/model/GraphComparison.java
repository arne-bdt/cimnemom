package io.github.arnebdt.cimnemom.nmm.model;

import io.github.arnebdt.cimnemom.text.WorkTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;

/**
 * Compares two graphs. The names of blank nodes have no effect. The comparison of Jena can need a time without an end, and nothing can stop it. This
 * one counts its time.
 *
 * <p>Each blank node gets a number (a color) from its statements, and then again from the numbers of the nodes beside it. Usually, all numbers are
 * different after some rounds, and only one assignment is possible. Otherwise, the comparison selects a pair of nodes and continues. A number can be
 * equal by accident, thus the last step always compares the statements.
 */
// [impl->dsn~file-limits~2]
final class GraphComparison {

    /**
     * Some blank nodes with their statements.
     *
     * @param colors     the first color of each blank node
     * @param statements a value of 0 or more is a blank node. A negative one is a different node.
     */
    private record Part(long[] colors, List<Statement> statements) {
    }

    private record Statement(int subject, int predicate, int object) {
    }

    /** The present colors of the blank nodes of the two parts */
    private record Colors(long[] one, long[] other) {
    }

    private static final long OUT = 1;
    private static final long IN = 2;
    private static final long SELF = 3;
    private static final long NAMED = 4;
    private static final long SELECTED = 5;

    private final WorkTime work;
    /** The numbers of the nodes that are not blank. The two graphs use the same ones. */
    private final Map<Node, Integer> named = new HashMap<>();

    private GraphComparison(WorkTime work) {
        this.work = work;
    }

    static boolean isEqual(Graph one, Graph other, WorkTime work) {
        return one.size() == other.size() && new GraphComparison(work).compare(one, other);
    }

    private boolean compare(Graph one, Graph other) {
        // Most graphs have no blank nodes.
        if (one.stream().allMatch(triple -> isIn(other, triple))) {
            return true;
        }
        var blank = new ArrayList<Triple>();
        boolean isSame = one.stream().allMatch(triple -> isBlank(triple) ? blank.add(triple) : isIn(other, triple));
        if (!isSame) {
            return false;
        }
        var otherBlank = new ArrayList<Triple>();
        other.stream().filter(triple -> {
            work.step();
            return isBlank(triple);
        }).forEach(otherBlank::add);
        return blank.size() == otherBlank.size() && isEqual(part(blank), part(otherBlank));
    }

    private boolean isIn(Graph graph, Triple triple) {
        work.step();
        return graph.contains(triple);
    }

    private static boolean isBlank(Triple triple) {
        return triple.getSubject().isBlank() || triple.getObject().isBlank();
    }

    private Part part(List<Triple> triples) {
        var blank = new HashMap<Node, Integer>();
        var statements = new ArrayList<Statement>(triples.size());
        for (var triple : triples) {
            work.step();
            statements.add(new Statement(number(triple.getSubject(), blank), number(triple.getPredicate(), blank), number(triple.getObject(), blank)));
        }
        return new Part(new long[blank.size()], statements);
    }

    private int number(Node node, Map<Node, Integer> blank) {
        return node.isBlank() ? blank.computeIfAbsent(node, name -> blank.size()) : -1 - named.computeIfAbsent(node, name -> named.size());
    }

    /**
     * Compare the separate groups of blank nodes. If a group is equal to more than one group, each of them is correct. Thus equal groups do not multiply
     * the time.
     */
    private boolean isEqual(Part one, Part other) {
        if (one.colors().length != other.colors().length) {
            return false;
        }
        var colors = refine(one, other, new int[0], new int[0], 0);
        if (colors == null) {
            return false;
        }
        var open = new HashMap<List<Long>, List<Part>>();
        for (var group : groups(new Part(colors.other(), other.statements()))) {
            open.computeIfAbsent(sorted(group), key -> new ArrayList<>()).add(group);
        }
        for (var group : groups(new Part(colors.one(), one.statements()))) {
            var similar = open.getOrDefault(sorted(group), List.of());
            int found = 0;
            while (found < similar.size() && !isEqualGroup(group, similar.get(found))) {
                work.step();
                found++;
            }
            if (found == similar.size()) {
                return false;
            }
            // The sequence is not important, and the removal of the last one is quick.
            similar.set(found, similar.getLast());
            similar.removeLast();
        }
        return true;
    }

    private static List<Long> sorted(Part part) {
        return Arrays.stream(part.colors()).sorted().boxed().toList();
    }

    /** Divide the statements into groups that have no blank node together. */
    private List<Part> groups(Part part) {
        var parents = new int[part.colors().length];
        Arrays.setAll(parents, i -> i);
        for (var statement : part.statements()) {
            work.step();
            if (statement.subject() >= 0 && statement.object() >= 0) {
                parents[first(parents, statement.subject())] = first(parents, statement.object());
            }
        }
        var numbers = new int[parents.length];
        var sizes = new int[parents.length];
        for (int i = 0; i < parents.length; i++) {
            numbers[i] = sizes[first(parents, i)]++;
        }
        var groups = new HashMap<Integer, Part>();
        for (int i = 0; i < parents.length; i++) {
            work.step();
            int first = first(parents, i);
            groups.computeIfAbsent(first, key -> new Part(new long[sizes[key]], new ArrayList<>())).colors()[numbers[i]] = part.colors()[i];
        }
        for (var statement : part.statements()) {
            work.step();
            int subject = statement.subject();
            int object = statement.object();
            groups.get(first(parents, Math.max(subject, object))).statements()
                    .add(new Statement(subject < 0 ? subject : numbers[subject], statement.predicate(), object < 0 ? object : numbers[object]));
        }
        return new ArrayList<>(groups.values());
    }

    private static int first(int[] parents, int node) {
        while (parents[node] != node) {
            parents[node] = parents[parents[node]];
            node = parents[node];
        }
        return node;
    }

    /** Select pairs of nodes until only one assignment is possible. After an incorrect pair, try the next one. This needs no recursion and little memory. */
    private boolean isEqualGroup(Part one, Part other) {
        if (one.statements().size() != other.statements().size()) {
            return false;
        }
        int size = one.colors().length;
        var expected = new HashSet<>(other.statements());
        var selected = new int[size];
        var partners = new int[size];
        int pairs = 0;
        while (true) {
            var colors = refine(one, other, selected, partners, pairs);
            int next = colors == null ? -1 : ambiguous(colors.one());
            if (next >= 0) {
                selected[pairs] = next;
                partners[pairs] = partner(colors, next, 0);
                pairs++;
                continue;
            }
            if (colors != null && isEqual(one, colors, expected)) {
                return true;
            }
            while (true) {
                if (pairs == 0) {
                    return false;
                }
                pairs--;
                int last = partner(refine(one, other, selected, partners, pairs), selected[pairs], partners[pairs] + 1);
                if (last >= 0) {
                    partners[pairs++] = last;
                    break;
                }
            }
        }
    }

    /** Find a node of the smallest set of nodes with the same color, or -1 if all colors are different. */
    private int ambiguous(long[] colors) {
        var numbers = new HashMap<Long, Integer>();
        for (long color : colors) {
            work.step();
            numbers.merge(color, 1, Integer::sum);
        }
        int best = -1;
        int smallest = Integer.MAX_VALUE;
        for (int i = 0; i < colors.length; i++) {
            int number = numbers.get(colors[i]);
            if (number > 1 && number < smallest) {
                best = i;
                smallest = number;
            }
        }
        return best;
    }

    /** The first node of the other part with the same color, from a position on, or -1 */
    private int partner(Colors colors, int node, int from) {
        for (int i = from; i < colors.other().length; i++) {
            work.step();
            if (colors.other()[i] == colors.one()[node]) {
                return i;
            }
        }
        return -1;
    }

    private boolean isEqual(Part one, Colors colors, HashSet<Statement> expected) {
        var positions = new HashMap<Long, Integer>();
        for (int i = 0; i < colors.other().length; i++) {
            positions.put(colors.other()[i], i);
        }
        for (var statement : one.statements()) {
            work.step();
            int subject = statement.subject();
            int object = statement.object();
            if (!expected.contains(new Statement(subject < 0 ? subject : positions.get(colors.one()[subject]), statement.predicate(),
                    object < 0 ? object : positions.get(colors.one()[object])))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Calculate the colors of the nodes until there are no more differences between them.
     *
     * @param pairs the number of pairs that are selected
     * @return the colors of the two parts, or null if the parts are different
     */
    private Colors refine(Part one, Part other, int[] selected, int[] partners, int pairs) {
        var colors = new Colors(one.colors().clone(), other.colors().clone());
        for (int i = 0; i < pairs; i++) {
            work.step();
            colors.one()[selected[i]] = mix(SELECTED, i);
            colors.other()[partners[i]] = mix(SELECTED, i);
        }
        long number = 0;
        while (true) {
            var sorted = colors.one().clone();
            var otherSorted = colors.other().clone();
            Arrays.sort(sorted);
            Arrays.sort(otherSorted);
            if (!Arrays.equals(sorted, otherSorted)) {
                return null;
            }
            long before = number;
            number = 0;
            for (int i = 0; i < sorted.length; i++) {
                work.step();
                number += i == 0 || sorted[i] != sorted[i - 1] ? 1 : 0;
            }
            if (number == before) {
                return colors;
            }
            colors = new Colors(next(one, colors.one()), next(other, colors.other()));
        }
    }

    private long[] next(Part part, long[] colors) {
        var sums = new long[colors.length];
        for (var statement : part.statements()) {
            work.step();
            int subject = statement.subject();
            int object = statement.object();
            boolean isSelf = subject == object;
            // The sequence of the statements has no effect on a sum.
            if (subject >= 0) {
                sums[subject] += mix(mix(OUT, statement.predicate()), isSelf ? SELF : color(object, colors));
            }
            if (object >= 0) {
                sums[object] += mix(mix(IN, statement.predicate()), isSelf ? SELF : color(subject, colors));
            }
        }
        for (int i = 0; i < sums.length; i++) {
            sums[i] = mix(colors[i], sums[i]);
        }
        return sums;
    }

    private static long color(int node, long[] colors) {
        return node >= 0 ? colors[node] : mix(NAMED, node);
    }

    /** Mix all bits of two values (the last step of SplitMix64). */
    private static long mix(long one, long other) {
        long value = one * 0x9E3779B97F4A7C15L + Long.rotateLeft(other, 32) * 0xD6E8FEB86659FD93L + 0x2545F4914F6CDD1DL;
        value = (value ^ value >>> 30) * 0xBF58476D1CE4E5B9L;
        value = (value ^ value >>> 27) * 0x94D049BB133111EBL;
        return value ^ value >>> 31;
    }
}
