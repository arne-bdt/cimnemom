package io.github.arnebdt.cimnemom.core.store;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Spliterator;
import java.util.function.Consumer;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import java.util.zip.CRC32C;
import org.apache.jena.datatypes.RDFDatatype;
import org.apache.jena.datatypes.TypeMapper;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.graph.impl.GraphBase;
import org.apache.jena.util.iterator.ExtendedIterator;
import org.apache.jena.util.iterator.NiceIterator;

/**
 * A graph in one block of bytes, usually a file in the address space of the process. Nobody can change it, thus many threads can read it.
 *
 * <p>Each term has a number. The first numbers are the names with the form urn:uuid, then the other IRIs, then all other terms. The
 * triples are in the sequence of subject, predicate and object. Two lists contain their positions in the sequence of the predicates,
 * and in the sequence of the objects. A small filter shows for most unknown terms that the graph does not contain them. This makes
 * searches in many graphs fast. {@link GraphPacker} makes the bytes.
 */
final class PackedGraph extends GraphBase {

    static final String UUID = "urn:uuid:";
    static final int UUID_LENGTH = UUID.length() + 36;
    /** The first bytes contain the version of the format. */
    static final long FORMAT = 0x3130_4752_4e43L;
    static final int HEADER = 64;
    static final byte IRI = 0;
    static final byte BLANK = 1;
    static final byte STRING = 2;
    static final byte LANGUAGE = 3;
    static final byte TYPED = 4;

    /** No term has an empty form. */
    static final byte[] UNSUPPORTED = new byte[0];
    private static final int NONE = -1;
    private static final int ANY = -2;
    private static final int LINEAR_SEARCH = 8;
    private static final int MAX_KEPT_IRIS = 4096;

    private static final byte[] HEX = "0123456789abcdef".getBytes(StandardCharsets.ISO_8859_1);

    private final ByteBuffer bytes;
    private final int terms;
    private final int uuids;
    private final int triples;
    private final int slots;
    private final int words;
    private final int uuidAt;
    private final int slotAt;
    private final int textAt;
    private final int subjectAt;
    private final int objectAt;
    private final int predicateAt;
    private final int tripleSubjectAt;
    private final int tripleObjectAt;
    private final int byPredicateAt;
    private final int byObjectAt;
    private final int triplePredicateAt;
    private final int heapAt;
    private final Node[] predicates;
    private final Map<Node, Integer> predicateNumbers = new HashMap<>();
    private final RDFDatatype[] types;
    private final Map<String, Integer> typeNumbers = new HashMap<>();
    /** The IRIs that are not a urn:uuid are usually classes and enumeration values. Two threads can make the same node, and this is correct. */
    private final Node[] iris;
    /** An empty result never changes, thus all threads can use the same object. */
    private final Found nothing = new Found(0, 0, 0, ANY, null, null);

    private PackedGraph(ByteBuffer source) {
        bytes = source.order(ByteOrder.LITTLE_ENDIAN);
        terms = bytes.getInt(16);
        uuids = bytes.getInt(20);
        int iriCount = bytes.getInt(24);
        triples = bytes.getInt(28);
        int predicateCount = bytes.getInt(32);
        int typeCount = bytes.getInt(36);
        slots = bytes.getInt(40);
        words = words(terms);
        uuidAt = HEADER + words * 8;
        slotAt = uuidAt + uuids * 16;
        textAt = slotAt + slots * 4;
        subjectAt = textAt + (terms - uuids + 1) * 4;
        objectAt = subjectAt + (terms + 1) * 4;
        predicateAt = objectAt + (terms + 1) * 4;
        int predicateTermAt = predicateAt + (predicateCount + 1) * 4;
        int typeAt = predicateTermAt + predicateCount * 4;
        tripleSubjectAt = typeAt + typeCount * 4;
        tripleObjectAt = tripleSubjectAt + triples * 4;
        byPredicateAt = tripleObjectAt + triples * 4;
        byObjectAt = byPredicateAt + triples * 4;
        triplePredicateAt = byObjectAt + triples * 4;
        heapAt = triplePredicateAt + triples * 2;
        iris = new Node[Math.min(iriCount, MAX_KEPT_IRIS)];
        types = new RDFDatatype[typeCount];
        for (int i = 0; i < typeCount; i++) {
            var name = node(bytes.getInt(typeAt + i * 4)).getURI();
            types[i] = TypeMapper.getInstance().getSafeTypeByName(name);
            typeNumbers.put(name, i);
        }
        predicates = new Node[predicateCount];
        for (int i = 0; i < predicateCount; i++) {
            predicates[i] = node(bytes.getInt(predicateTermAt + i * 4));
            predicateNumbers.put(predicates[i], i);
        }
    }

    /**
     * Read a graph.
     *
     * @return null if the bytes are damaged, or if they have a different format
     */
    static PackedGraph of(ByteBuffer source) {
        var bytes = source.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        if (bytes.limit() < HEADER || bytes.getLong(0) != FORMAT || bytes.getInt(12) != bytes.limit() || bytes.getInt(8) != checksum(bytes)) {
            return null;
        }
        return new PackedGraph(bytes);
    }

    /** The checksum of all bytes after the checksum. */
    static int checksum(ByteBuffer bytes) {
        var checksum = new CRC32C();
        checksum.update(bytes.duplicate().position(12));
        return (int) checksum.getValue();
    }

    ByteBuffer bytes() {
        return bytes.duplicate().order(ByteOrder.LITTLE_ENDIAN).rewind();
    }

    /** The triples from one position to another one. They are in the sequence of their subjects. */
    Iterator<Triple> triples(int from, int until) {
        return new Found(0, from, Math.min(until, triples), ANY, null, null);
    }

    Triple triple(int position) {
        return triples(position, position + 1).next();
    }

    // Terms

    static long hash(long high, long low) {
        long mixed = (high ^ Long.rotateLeft(low, 29)) * 0x9e3779b97f4a7c15L;
        mixed = (mixed ^ (mixed >>> 32)) * 0xd6e8feb86659fd93L;
        return mixed ^ (mixed >>> 32);
    }

    static long hash(byte[] text) {
        return hash(Arrays.hashCode(text), text.length);
    }

    /** The first position for a hash value. */
    static int slot(long hash, int slots) {
        return (int) ((hash >>> 32) * slots >>> 32);
    }

    /** The size of the filter: approximately 8 bits for each term. */
    static int words(int terms) {
        return terms / 8 + 1;
    }

    /** The number of the word in the filter that belongs to a hash value. */
    static int word(long hash, int words) {
        return (int) ((hash & 0xffffffffL) * words >>> 32);
    }

    /** The bits in the word of the filter. They are set if the graph contains the term. */
    static long bits(long hash) {
        return 1L << (hash >>> 32) | 1L << (hash >>> 38) | 1L << (hash >>> 44);
    }

    private boolean isPossible(long hash) {
        long bits = bits(hash);
        return (bytes.getLong(HEADER + word(hash, words) * 8) & bits) == bits;
    }

    /** One half of a UUID. The result is wrong if the text is not a UUID. Thus {@link #isUuid} comes first. */
    static long uuidPart(String iri, boolean high) {
        long value = 0;
        int start = UUID.length() + (high ? 0 : 19);
        int end = UUID.length() + (high ? 18 : 36);
        for (int i = start; i < end; i++) {
            char c = iri.charAt(i);
            if (c != '-') {
                value = value << 4 | (c <= '9' ? c - '0' : c - 'a' + 10);
            }
        }
        return value;
    }

    /** Test if an IRI is a urn:uuid with small letters. Only such an IRI is equal to its short form. */
    static boolean isUuid(String iri) {
        if (iri.length() != UUID_LENGTH || !iri.startsWith(UUID)) {
            return false;
        }
        int start = UUID.length();
        if (iri.charAt(start + 8) != '-' || iri.charAt(start + 13) != '-' || iri.charAt(start + 18) != '-' || iri.charAt(start + 23) != '-') {
            return false;
        }
        int digits = 0;
        for (int i = start; i < UUID_LENGTH; i++) {
            char c = iri.charAt(i);
            if (c >= '0' && c <= '9' || c >= 'a' && c <= 'f') {
                digits++;
            }
        }
        return digits == 32;
    }

    /** The bytes of a term that is not a urn:uuid, or {@link #UNSUPPORTED}. */
    static byte[] text(Node node, Map<String, Integer> types) {
        if (node.isURI()) {
            return text(IRI, node.getURI());
        }
        if (node.isBlank()) {
            return text(BLANK, node.getBlankNodeLabel());
        }
        if (!node.isLiteral() || node.getLiteralBaseDirection() != null) {
            return UNSUPPORTED;
        }
        if (!node.getLiteralLanguage().isEmpty()) {
            return text(LANGUAGE, node.getLiteralLanguage() + "\0" + node.getLiteralLexicalForm());
        }
        var type = node.getLiteralDatatypeURI();
        if (type.equals("http://www.w3.org/2001/XMLSchema#string")) {
            return text(STRING, node.getLiteralLexicalForm());
        }
        var number = types.get(type);
        return number == null ? UNSUPPORTED : text((byte) (TYPED + number), node.getLiteralLexicalForm());
    }

    /** A half of a character pair is possible in Java, but not in UTF-8. */
    private static boolean isCorrect(String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isSurrogate(c)) {
                if (!Character.isHighSurrogate(c) || i + 1 == text.length() || !Character.isLowSurrogate(text.charAt(i + 1))) {
                    return false;
                }
                i++;
            }
        }
        return true;
    }

    private static byte[] text(byte form, String text) {
        if (!isCorrect(text)) {
            return UNSUPPORTED;
        }
        var encoded = text.getBytes(StandardCharsets.UTF_8);
        var result = new byte[encoded.length + 1];
        result[0] = form;
        System.arraycopy(encoded, 0, result, 1, encoded.length);
        return result;
    }

    private Node node(int term) {
        if (term < uuids) {
            return NodeFactory.createURI(uuid(bytes.getLong(uuidAt + term * 16), bytes.getLong(uuidAt + term * 16 + 8)));
        }
        int number = term - uuids;
        var kept = number < iris.length ? iris[number] : null;
        if (kept != null) {
            return kept;
        }
        var text = text(number);
        var string = new String(text, 1, text.length - 1, StandardCharsets.UTF_8);
        int form = text[0] & 0xff;
        return switch (form) {
            case IRI -> {
                var node = NodeFactory.createURI(string);
                if (number < iris.length) {
                    iris[number] = node;
                }
                yield node;
            }
            case BLANK -> NodeFactory.createBlankNode(string);
            case STRING -> NodeFactory.createLiteralString(string);
            case LANGUAGE -> NodeFactory.createLiteralLang(string.substring(string.indexOf('\0') + 1), string.substring(0, string.indexOf('\0')));
            default -> NodeFactory.createLiteralDT(string, types[form - TYPED]);
        };
    }

    private static String uuid(long high, long low) {
        var text = new byte[UUID_LENGTH];
        for (int i = 0; i < UUID.length(); i++) {
            text[i] = (byte) UUID.charAt(i);
        }
        int at = UUID.length();
        for (int i = 0; i < 32; i++) {
            if (i == 8 || i == 12 || i == 16 || i == 20) {
                text[at++] = '-';
            }
            text[at++] = HEX[(int) ((i < 16 ? high : low) >>> (60 - (i % 16) * 4)) & 15];
        }
        return new String(text, StandardCharsets.ISO_8859_1);
    }

    /** The number of a term, or {@link #NONE}. */
    private int term(Node node) {
        return node.isURI() && isUuid(node.getURI()) ? term(uuidPart(node.getURI(), true), uuidPart(node.getURI(), false)) : term(text(node, typeNumbers));
    }

    private int term(long high, long low) {
        long hash = hash(high, low);
        if (slots == 0 || !isPossible(hash)) {
            return NONE;
        }
        for (int slot = slot(hash, slots); ; slot = slot + 1 == slots ? 0 : slot + 1) {
            int term = bytes.getInt(slotAt + slot * 4) - 1;
            if (term < 0 || term < uuids && bytes.getLong(uuidAt + term * 16) == high && bytes.getLong(uuidAt + term * 16 + 8) == low) {
                return term;
            }
        }
    }

    private int term(byte[] text) {
        long hash = hash(text);
        if (slots == 0 || text.length == 0 || !isPossible(hash)) {
            return NONE;
        }
        for (int slot = slot(hash, slots); ; slot = slot + 1 == slots ? 0 : slot + 1) {
            int term = bytes.getInt(slotAt + slot * 4) - 1;
            if (term < 0 || term >= uuids && isText(term - uuids, text)) {
                return term;
            }
        }
    }

    /**
     * The positions of the triples that the other graph does not contain. This looks for each term only one time and makes no nodes. Thus it is much faster
     * than a search for each triple.
     */
    BitSet missingIn(PackedGraph other) {
        var numbers = new int[terms];
        for (int term = 0; term < terms; term++) {
            numbers[term] = term < uuids ? other.term(bytes.getLong(uuidAt + term * 16), bytes.getLong(uuidAt + term * 16 + 8)) : other.term(textFor(other, term));
        }
        var names = Arrays.stream(predicates).mapToInt(predicate -> other.predicateNumbers.getOrDefault(predicate, NONE)).toArray();
        var missing = new BitSet(triples);
        for (int triple = 0; triple < triples; triple++) {
            if (!other.contains(numbers[bytes.getInt(tripleSubjectAt + triple * 4)], names[predicateOf(triple)], numbers[objectOf(triple)])) {
                missing.set(triple);
            }
        }
        return missing;
    }

    private boolean contains(int subject, int predicate, int object) {
        if (subject < 0 || predicate < 0 || object < 0) {
            return false;
        }
        int end = list(subjectAt, subject + 1);
        int start = first(0, list(subjectAt, subject), end, false, predicate);
        start = first(0, start, first(0, start, end, false, predicate + 1), true, object);
        return start < end && predicateOf(start) == predicate && objectOf(start) == object;
    }

    /** The bytes of a term as the other graph writes them. Each graph has its own numbers for the types of literals. */
    private byte[] textFor(PackedGraph other, int term) {
        var text = text(term - uuids);
        int type = (text[0] & 0xff) - TYPED;
        if (type >= 0) {
            var number = other.typeNumbers.get(types[type].getURI());
            if (number == null) {
                return UNSUPPORTED;
            }
            text[0] = (byte) (TYPED + number);
        }
        return text;
    }

    private byte[] text(int number) {
        int start = heapAt + bytes.getInt(textAt + number * 4);
        var text = new byte[heapAt + bytes.getInt(textAt + number * 4 + 4) - start];
        bytes.get(start, text);
        return text;
    }

    private boolean isText(int number, byte[] text) {
        int start = heapAt + bytes.getInt(textAt + number * 4);
        if (heapAt + bytes.getInt(textAt + number * 4 + 4) - start != text.length) {
            return false;
        }
        for (int i = 0; i < text.length; i++) {
            if (bytes.get(start + i) != text[i]) {
                return false;
            }
        }
        return true;
    }

    // Search

    @Override
    protected int graphBaseSize() {
        return triples;
    }

    @Override
    protected boolean graphBaseContains(Triple pattern) {
        return search(pattern).hasNext();
    }

    @Override
    protected ExtendedIterator<Triple> graphBaseFind(Triple pattern) {
        return search(pattern);
    }

    /** The number of the results is usually known. Thus {@link Stream#count()} makes no nodes. Many threads can share the work. */
    @Override
    public Stream<Triple> stream(Node subject, Node predicate, Node object) {
        checkOpen();
        return StreamSupport.stream(search(Triple.createMatch(subject, predicate, object)), false);
    }

    private int number(Node node) {
        return node == null || !node.isConcrete() ? ANY : term(node);
    }

    private int predicateOf(int triple) {
        return bytes.getShort(triplePredicateAt + triple * 2) & 0xffff;
    }

    private int objectOf(int triple) {
        return bytes.getInt(tripleObjectAt + triple * 4);
    }

    private Found search(Triple pattern) {
        // In a search in many graphs, most of them do not know the subject. Thus this test comes first.
        int subject = number(pattern.getSubject());
        if (subject == NONE) {
            return nothing;
        }
        var name = pattern.getPredicate();
        int predicate = name == null || !name.isConcrete() ? ANY : predicateNumbers.getOrDefault(name, NONE);
        int object = predicate == NONE ? NONE : number(pattern.getObject());
        if (object == NONE) {
            return nothing;
        }
        int index = 0;
        int start = 0;
        int end = triples;
        if (subject >= 0) {
            start = list(subjectAt, subject);
            end = list(subjectAt, subject + 1);
        } else if (object >= 0) {
            index = byObjectAt;
            start = list(objectAt, object);
            end = list(objectAt, object + 1);
        } else if (predicate >= 0) {
            index = byPredicateAt;
            start = list(predicateAt, predicate);
            end = list(predicateAt, predicate + 1);
        }
        if (predicate >= 0 && index != byPredicateAt) {
            // In each list for one term, the predicates are in their sequence.
            start = first(index, start, end, false, predicate);
            end = first(index, start, end, false, predicate + 1);
            if (subject >= 0 && object >= 0) {
                // For a subject and a predicate, the objects are in their sequence.
                start = first(index, start, end, true, object);
                end = start < end && objectOf(start) == object ? start + 1 : start;
            }
        }
        return new Found(index, start, end, subject >= 0 && predicate < 0 ? object : ANY, subject >= 0 ? pattern.getSubject() : null, object >= 0 ? pattern.getObject() : null);
    }

    private int list(int start, int number) {
        return bytes.getInt(start + number * 4);
    }

    private int triple(int index, int position) {
        return index == 0 ? position : bytes.getInt(index + position * 4);
    }

    /** The first position with this predicate or object, or a later one. */
    private int first(int index, int from, int to, boolean isObject, int wanted) {
        int low = from;
        int high = to;
        while (high - low > LINEAR_SEARCH) {
            int middle = (low + high) >>> 1;
            int triple = triple(index, middle);
            if ((isObject ? objectOf(triple) : predicateOf(triple)) < wanted) {
                low = middle + 1;
            } else {
                high = middle;
            }
        }
        while (low < high) {
            int triple = triple(index, low);
            if ((isObject ? objectOf(triple) : predicateOf(triple)) >= wanted) {
                break;
            }
            low++;
        }
        return low;
    }

    /**
     * The results of a search: a part of a list. It is the iterator and also the source of a stream, thus the two give the same results.
     * Only one thread can use an object, but a stream can split it for more threads.
     */
    private final class Found extends NiceIterator<Triple> implements Spliterator<Triple> {
        /** The list with the positions of the triples, or 0. */
        private final int index;
        /** Only the triples with this object are results, or {@link PackedGraph#ANY} if all triples of the part are results. */
        private final int wanted;
        private final Node subjectNode;
        private final Node objectNode;
        private final int end;
        private int position;
        private int lastSubject = NONE;
        private Node lastSubjectNode;

        private Found(int index, int start, int end, int wanted, Node subjectNode, Node objectNode) {
            this.index = index;
            this.position = start;
            this.end = end;
            this.wanted = wanted;
            this.subjectNode = subjectNode;
            this.objectNode = objectNode;
        }

        @Override
        public boolean hasNext() {
            if (wanted != ANY) {
                while (position < end && objectOf(triple(index, position)) != wanted) {
                    position++;
                }
            }
            return position < end;
        }

        @Override
        public Triple next() {
            if (!hasNext()) {
                throw new NoSuchElementException();
            }
            return make(triple(index, position++));
        }

        @Override
        public boolean tryAdvance(Consumer<? super Triple> action) {
            Objects.requireNonNull(action);
            if (!hasNext()) {
                return false;
            }
            action.accept(make(triple(index, position++)));
            return true;
        }

        @Override
        public void forEachRemaining(Consumer<? super Triple> action) {
            Objects.requireNonNull(action);
            while (hasNext()) {
                action.accept(make(triple(index, position++)));
            }
        }

        @Override
        public Spliterator<Triple> trySplit() {
            int middle = (position + end) >>> 1;
            if (middle == position) {
                return null;
            }
            var first = new Found(index, position, middle, wanted, subjectNode, objectNode);
            position = middle;
            return first;
        }

        @Override
        public long estimateSize() {
            return end - position;
        }

        @Override
        public int characteristics() {
            return ORDERED | DISTINCT | NONNULL | IMMUTABLE | (wanted == ANY ? SIZED | SUBSIZED : 0);
        }

        private Triple make(int triple) {
            return Triple.create(subject(triple), predicates[predicateOf(triple)], objectNode != null ? objectNode : node(objectOf(triple)));
        }

        /** Usually, the triples of one subject come together. */
        private Node subject(int triple) {
            if (subjectNode != null) {
                return subjectNode;
            }
            int number = bytes.getInt(tripleSubjectAt + triple * 4);
            if (number != lastSubject) {
                lastSubject = number;
                lastSubjectNode = node(number);
            }
            return lastSubjectNode;
        }
    }
}
