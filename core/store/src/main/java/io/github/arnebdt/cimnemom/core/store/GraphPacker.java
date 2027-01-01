package io.github.arnebdt.cimnemom.core.store;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;

/**
 * Makes a small graph that nobody can change, for example directly from a file. It can get the same triple more than one time. Use a packer in one
 * thread and for one graph.
 *
 * <p>It needs no sorting of terms, and it puts the triples into their sequences by counting. Thus the time increases only linearly.
 */
public final class GraphPacker implements Consumer<Triple> {

    private static final int MAX_TYPES = 256 - PackedGraph.TYPED;
    private static final int MAX_PREDICATES = 1 << 16;

    /** While the packer collects triples, each group of terms has its own numbers. */
    private static final int GROUP = 1 << 30;

    private final Map<Node, Integer> numbers = new HashMap<>();
    private final Map<Node, Integer> predicates = new HashMap<>();
    private final Map<String, Integer> types = new HashMap<>();
    private long[] uuids = new long[1 << 12];
    private int uuidCount;
    private byte[][] iris = new byte[1 << 6][];
    private int iriCount;
    private byte[][] texts = new byte[1 << 12][];
    private int textCount;
    private int[] subjects = new int[1 << 12];
    private int[] objects = new int[1 << 12];
    private int[] names = new int[1 << 12];
    private int triples;
    private Node lastSubject;
    private int lastNumber;

    /** @throws IllegalArgumentException if the store cannot keep a term, for example a triple term or a half of a character */
    @Override
    public void accept(Triple triple) {
        // Usually, the triples of one subject come together.
        int subject = triple.getSubject().equals(lastSubject) ? lastNumber : number(triple.getSubject());
        lastSubject = triple.getSubject();
        lastNumber = subject;
        int object = number(triple.getObject());
        var name = predicates.get(triple.getPredicate());
        if (name == null) {
            number(triple.getPredicate());
            name = predicates.size();
            predicates.put(triple.getPredicate(), name);
            require(name < MAX_PREDICATES, "It has too many different properties.");
        }
        if (triples == subjects.length) {
            subjects = Arrays.copyOf(subjects, triples * 2);
            objects = Arrays.copyOf(objects, triples * 2);
            names = Arrays.copyOf(names, triples * 2);
        }
        subjects[triples] = subject;
        objects[triples] = object;
        names[triples++] = name;
    }

    private int number(Node node) {
        var known = numbers.get(node);
        if (known != null) {
            return known;
        }
        int number;
        if (node.isURI() && PackedGraph.isUuid(node.getURI())) {
            if (uuidCount * 2 == uuids.length) {
                uuids = Arrays.copyOf(uuids, uuids.length * 2);
            }
            uuids[uuidCount * 2] = PackedGraph.uuidPart(node.getURI(), true);
            uuids[uuidCount * 2 + 1] = PackedGraph.uuidPart(node.getURI(), false);
            number = uuidCount++;
        } else {
            if (node.isLiteral() && !types.containsKey(node.getLiteralDatatypeURI())) {
                var type = node.getLiteralDatatypeURI();
                number(NodeFactory.createURI(type));
                types.put(type, types.size());
                require(types.size() <= MAX_TYPES, "It has too many different data types.");
            }
            var text = PackedGraph.text(node, types);
            require(text.length > 0, "It contains the term " + node);
            if (node.isURI()) {
                iris = grow(iris, iriCount);
                iris[iriCount] = text;
                number = GROUP | iriCount++;
            } else {
                texts = grow(texts, textCount);
                texts[textCount] = text;
                number = 2 * GROUP | textCount++;
            }
        }
        numbers.put(node, number);
        return number;
    }

    private static void require(boolean isSupported, String reason) {
        if (!isSupported) {
            throw new IllegalArgumentException("The store cannot keep this graph. " + reason);
        }
    }

    private static byte[][] grow(byte[][] list, int used) {
        return used < list.length ? list : Arrays.copyOf(list, used * 2);
    }

    /** The final number of a term: first the UUIDs, then the IRIs, then all others. */
    private int position(int number) {
        int inGroup = number & (GROUP - 1);
        return switch (number >>> 30) {
            case 0 -> inGroup;
            case 1 -> uuidCount + inGroup;
            default -> uuidCount + iriCount + inGroup;
        };
    }

    /** Make the graph. */
    public Graph pack() {
        return PackedGraph.of(bytes());
    }

    ByteBuffer bytes() {
        int terms = uuidCount + iriCount + textCount;
        for (int i = 0; i < triples; i++) {
            subjects[i] = position(subjects[i]);
            objects[i] = position(objects[i]);
        }
        // Each step keeps the sequence of the step before. Thus the result is in the sequence of subject, predicate and object.
        var sequence = new int[triples];
        Arrays.setAll(sequence, i -> i);
        sequence = sort(sequence, objects, offsets(objects, terms));
        sequence = sort(sequence, names, offsets(names, predicates.size()));
        sequence = withoutEqual(sort(sequence, subjects, offsets(subjects, terms)));
        triples = sequence.length;
        var sortedSubjects = select(subjects, sequence);
        var sortedNames = select(names, sequence);
        var sortedObjects = select(objects, sequence);

        int slots = terms + terms / 2 + 1;
        long heap = Arrays.stream(iris, 0, iriCount).mapToLong(text -> text.length).sum() + Arrays.stream(texts, 0, textCount).mapToLong(text -> text.length).sum();
        long size = PackedGraph.HEADER + PackedGraph.words(terms) * 8L + uuidCount * 16L + slots * 4L + (terms - uuidCount + 1) * 4L + (terms + 1) * 8L + (predicates.size() * 2L + 1) * 4
                + types.size() * 4L + triples * 18L + heap;
        require(size <= Integer.MAX_VALUE - 64, "It is larger than 2 GB.");
        var bytes = ByteBuffer.allocate((int) size).order(ByteOrder.LITTLE_ENDIAN);
        bytes.putLong(PackedGraph.FORMAT).putInt(0).putInt((int) size).putInt(terms).putInt(uuidCount).putInt(iriCount).putInt(triples)
                .putInt(predicates.size()).putInt(types.size()).putInt(slots).position(PackedGraph.HEADER);
        writeTerms(bytes, slots);
        put(bytes, offsets(sortedSubjects, terms));
        put(bytes, offsets(sortedObjects, terms));
        put(bytes, offsets(sortedNames, predicates.size()));
        var list = new int[predicates.size()];
        predicates.forEach((node, name) -> list[name] = position(numbers.get(node)));
        put(bytes, list);
        var typeList = new int[types.size()];
        types.forEach((type, number) -> typeList[number] = position(numbers.get(NodeFactory.createURI(type))));
        put(bytes, typeList);
        put(bytes, sortedSubjects);
        put(bytes, sortedObjects);
        Arrays.setAll(sequence, i -> i);
        var byPredicate = sort(sequence, sortedNames, offsets(sortedNames, predicates.size()));
        put(bytes, byPredicate);
        put(bytes, sort(byPredicate, sortedObjects, offsets(sortedObjects, terms)));
        for (int name : sortedNames) {
            bytes.putShort((short) name);
        }
        for (int i = 0; i < iriCount; i++) {
            bytes.put(iris[i]);
        }
        for (int i = 0; i < textCount; i++) {
            bytes.put(texts[i]);
        }
        bytes.flip();
        return bytes.putInt(8, PackedGraph.checksum(bytes));
    }

    private int[] withoutEqual(int[] sequence) {
        int count = 0;
        for (int next : sequence) {
            int last = count == 0 ? -1 : sequence[count - 1];
            if (last < 0 || subjects[last] != subjects[next] || names[last] != names[next] || objects[last] != objects[next]) {
                sequence[count++] = next;
            }
        }
        return Arrays.copyOf(sequence, count);
    }

    private void writeTerms(ByteBuffer bytes, int slots) {
        var table = new int[slots];
        var filter = new long[PackedGraph.words(uuidCount + iriCount + textCount)];
        for (int i = 0; i < uuidCount; i++) {
            occupy(table, filter, PackedGraph.hash(uuids[i * 2], uuids[i * 2 + 1]), i);
        }
        for (int i = 0; i < iriCount; i++) {
            occupy(table, filter, PackedGraph.hash(iris[i]), uuidCount + i);
        }
        for (int i = 0; i < textCount; i++) {
            occupy(table, filter, PackedGraph.hash(texts[i]), uuidCount + iriCount + i);
        }
        put(bytes, filter);
        put(bytes, Arrays.copyOf(uuids, uuidCount * 2));
        put(bytes, table);
        int position = 0;
        for (int i = 0; i < iriCount; i++) {
            bytes.putInt(position);
            position += iris[i].length;
        }
        for (int i = 0; i < textCount; i++) {
            bytes.putInt(position);
            position += texts[i].length;
        }
        bytes.putInt(position);
    }

    private static void occupy(int[] table, long[] filter, long hash, int term) {
        filter[PackedGraph.word(hash, filter.length)] |= PackedGraph.bits(hash);
        int slot = PackedGraph.slot(hash, table.length);
        while (table[slot] != 0) {
            slot = slot + 1 == table.length ? 0 : slot + 1;
        }
        table[slot] = term + 1;
    }

    /** For each number, the position of its first entry in a sorted list. */
    private int[] offsets(int[] values, int numbers) {
        var offsets = new int[numbers + 1];
        for (int i = 0; i < triples; i++) {
            offsets[values[i] + 1]++;
        }
        for (int i = 0; i < numbers; i++) {
            offsets[i + 1] += offsets[i];
        }
        return offsets;
    }

    /** Sort by one value. Entries with an equal value keep their sequence. */
    private static int[] sort(int[] sequence, int[] values, int[] offsets) {
        var result = new int[sequence.length];
        for (int entry : sequence) {
            result[offsets[values[entry]]++] = entry;
        }
        return result;
    }

    private static int[] select(int[] values, int[] sequence) {
        var result = new int[sequence.length];
        for (int i = 0; i < result.length; i++) {
            result[i] = values[sequence[i]];
        }
        return result;
    }

    private static void put(ByteBuffer bytes, long[] values) {
        bytes.asLongBuffer().put(values);
        bytes.position(bytes.position() + values.length * 8);
    }

    private static void put(ByteBuffer bytes, int[] values) {
        bytes.asIntBuffer().put(values);
        bytes.position(bytes.position() + values.length * 4);
    }
}
