package io.github.arnebdt.cimnemom.data;

import com.github.luben.zstd.ZstdInputStream;
import com.github.luben.zstd.ZstdOutputStream;
import eu.neverblink.jelly.convert.jena.riot.JellyLanguage;
import io.github.arnebdt.cimnemom.text.CountedInput;
import io.github.arnebdt.cimnemom.text.NameLimit;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.GraphChange;
import io.github.arnebdt.cimnemom.version.GraphContent;
import io.github.arnebdt.cimnemom.version.GraphTasks;
import io.github.arnebdt.cimnemom.version.NodePool;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.riot.RiotException;
import org.apache.jena.riot.system.StreamRDFWriter;

/** Triples as bytes: the RDF format Jelly, compressed with Zstandard. */
// [impl->dsn~jelly-blobs~1]
public final class Blobs {

    /** Shows for each ASCII character if an IRI must not contain it. */
    private static final boolean[] NOT_IN_IRI = notInIri();

    private static final int LEVEL = 3;
    /** The first bytes of changes: "CNC1". */
    private static final int CHANGES = 0x434e4331;
    /** The first bytes of changes that also contain new graphs: "CNC2". */
    private static final int CHANGES_WITH_NEW = 0x434e4332;
    /** The first bytes of changes that also contain references to new graphs: "CNC3". */
    private static final int CHANGES_WITH_REFERENCES = 0x434e4333;
    /** What the entry of a graph contains in this format. */
    private static final int CHANGE = 0;
    private static final int NEW = 1;
    private static final int NEW_WITH_BASE = 2;
    private static final int REFERENCE = 3;
    private static final int REFERENCE_TO_REPLACEMENT = 4;
    /** The entry of a reference contains no triples. */
    private static final byte[] NOTHING = new byte[0];

    /**
     * @param base       the name of the base of a new graph, or null
     * @param statements the number of the triples that a reference adds, or 0
     * @param deletions  the number of the triples that a reference deletes, or 0
     */
    private record GraphEntry(Node name, int kind, Node base, int statements, int deletions) {

        private boolean isReference() {
            return kind == REFERENCE || kind == REFERENCE_TO_REPLACEMENT;
        }
    }

    /**
     * Finds the content of a reference.
     *
     * @param <T> the form of the content
     */
    // [impl->dsn~graph-references~2]
    public interface References<T> {
        T find(Node name, int statements);

        /** Find the change of an existing graph, and add it to the changes. */
        // [impl->dsn~replaced-graphs~1]
        default void replace(Changes changes, Node name, int deletions, int additions) {
            throw new VersionException(Code.INVALID, "The receiver does not support a reference to the change of the graph " + name + ".");
        }
    }

    private Blobs() {
    }

    public static byte[] write(Stream<Triple> triples) {
        // Jelly does not repeat the subject of the triple before.
        var subjects = new LinkedHashMap<Node, List<Triple>>();
        triples.forEach(t -> subjects.computeIfAbsent(t.getSubject(), s -> new ArrayList<>(4)).add(t));
        var bytes = new ByteArrayOutputStream();
        try (var out = new ZstdOutputStream(bytes, LEVEL)) {
            var writer = StreamRDFWriter.getWriterStream(out, JellyLanguage.JELLY);
            writer.start();
            subjects.values().forEach(list -> list.forEach(writer::triple));
            writer.finish();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    public static void read(byte[] blob, NodePool pool, Consumer<Triple> target) {
        try (var in = new ZstdInputStream(new ByteArrayInputStream(blob))) {
            JellyTriples.read(in, pool, length -> {
            }, target);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static Set<Triple> readTriples(byte[] blob) {
        return readTriples(blob, new NodePool());
    }

    public static Set<Triple> readTriples(byte[] blob, NodePool pool) {
        var triples = new HashSet<Triple>();
        read(blob, pool, triples::add);
        return triples;
    }

    /** Counts the names in all blobs of a request. Jelly also divides a name into a prefix and a short part. The database reads its own blobs without this limit. */
    // [impl->dsn~name-growth~3]
    private static final class Names {

        /** A thread adds this number of characters or bytes in one step. Thus the threads do not wait for each other. */
        private static final int STEP = 1 << 16;

        private final AtomicLong bytes = new AtomicLong();
        private final NameLimit limit = new NameLimit(bytes::get);

        private synchronized void add(long read, long names) {
            bytes.addAndGet(read);
            limit.add(names);
        }

        Set<Triple> readTriples(byte[] blob) {
            var triples = new HashSet<Triple>();
            // The bytes and the characters since the last step
            var counted = new long[2];
            try (var in = new CountedInput(new ZstdInputStream(new ByteArrayInputStream(blob)), number -> counted[0] += number)) {
                JellyTriples.read(in, new NodePool(), length -> {
                    counted[1] += length;
                    if (counted[1] >= STEP) {
                        add(counted[0], counted[1]);
                        Arrays.fill(counted, 0);
                    }
                }, triples::add);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            add(counted[0], counted[1]);
            return triples;
        }
    }

    /** Write all changes for the transfer to a different service. */
    // [impl->dsn~changes-transfer~3]
    public static void writeChanges(Changes changes, OutputStream target) {
        try {
            var out = new DataOutputStream(target);
            var graphs = List.copyOf(changes.graphs().entrySet());
            var created = graphs.stream().map(graph -> changes.created(graph.getKey())).toList();
            // An older store can read the first format. Thus the others are only for changes that need them.
            boolean hasReferences = graphs.stream().anyMatch(graph -> changes.isReference(graph.getKey()));
            boolean hasNew = hasReferences || created.stream().anyMatch(Optional::isPresent);
            out.writeInt(hasReferences ? CHANGES_WITH_REFERENCES : hasNew ? CHANGES_WITH_NEW : CHANGES);
            out.writeInt(graphs.size());
            // Two blobs for each graph: the deletions and the additions
            var blobs = new byte[graphs.size() * 2][];
            forEach(blobs.length, changes.isLarge(), i -> {
                if (changes.isReference(graphs.get(i / 2).getKey())) {
                    blobs[i] = NOTHING;
                    return;
                }
                var change = created.get(i / 2).filter(item -> item.base() != null).map(Changes.Created::step).orElse(graphs.get(i / 2).getValue());
                blobs[i] = write((i % 2 == 0 ? change.deletions() : change.additions()).stream());
            });
            for (int i = 0; i < blobs.length; i++) {
                if (i % 2 == 0) {
                    var name = graphs.get(i / 2).getKey();
                    writeName(out, name);
                    if (changes.isReference(name)) {
                        var change = graphs.get(i / 2).getValue();
                        boolean isReplacement = changes.isReplacementReference(name);
                        out.writeByte(isReplacement ? REFERENCE_TO_REPLACEMENT : REFERENCE);
                        out.writeInt(change.additions().size());
                        if (isReplacement) {
                            out.writeInt(change.deletions().size());
                        }
                    } else if (hasNew) {
                        writeKind(out, created.get(i / 2));
                    }
                }
                writeBytes(out, blobs[i]);
            }
            out.flush();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void writeName(DataOutputStream out, Node name) throws IOException {
        writeBytes(out, name.toString().getBytes(StandardCharsets.UTF_8));
    }

    // [impl->dsn~created-graphs~1]
    private static void writeKind(DataOutputStream out, Optional<Changes.Created> created) throws IOException {
        var base = created.map(Changes.Created::base).orElse(null);
        out.writeByte(created.isEmpty() ? CHANGE : base == null ? NEW : NEW_WITH_BASE);
        if (base != null) {
            writeName(out, base);
        }
    }

    private static void writeBytes(DataOutputStream out, byte[] bytes) throws IOException {
        out.writeInt(bytes.length);
        out.write(bytes);
    }

    private static void forEach(int count, boolean isLarge, IntConsumer work) {
        if (isLarge) {
            GraphTasks.forEach(IntStream.range(0, count).boxed().toList(), work::accept);
        } else {
            IntStream.range(0, count).forEach(work);
        }
    }

    public static Changes readChanges(InputStream source) {
        return readChanges(source, null);
    }

    /** @param references makes the reader of a new graph that the changes only refer to, or null if they must contain all triples */
    // [impl->dsn~graph-references~2]
    public static Changes readChanges(InputStream source, References<Supplier<Graph>> references) {
        var entries = new ArrayList<GraphEntry>();
        var blobs = readBlobs(source, entries, references != null);
        if (entries.stream().anyMatch(entry -> entry.kind() == NEW || entry.kind() == NEW_WITH_BASE)) {
            throw new VersionException(Code.INVALID, "Only a commit can contain new graphs in the binary format.");
        }
        var sets = readAll(blobs, Blobs::readTriples);
        var changes = new Changes();
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).kind() == REFERENCE) {
                changes.refer(entries.get(i).name(), entries.get(i).statements(), references.find(entries.get(i).name(), entries.get(i).statements()));
                continue;
            }
            if (entries.get(i).kind() == REFERENCE_TO_REPLACEMENT) {
                references.replace(changes, entries.get(i).name(), entries.get(i).deletions(), entries.get(i).statements());
                continue;
            }
            var change = changes.in(entries.get(i).name());
            sets.get(2 * i).forEach(change::delete);
            sets.get(2 * i + 1).forEach(change::add);
        }
        return changes;
    }

    /**
     * Read changes for a commit. Nobody can change the result, but it contains the bytes that the commit needs. Thus the service does
     * not write the same triples again.
     */
    // [impl->dsn~changes-transfer~3]
    public static Changes readFinalChanges(InputStream source) {
        return readFinalChanges(source, null);
    }

    /** @param references finds the content of a new graph that the changes only refer to, or null if they must contain all triples */
    // [impl->dsn~graph-references~2]
    public static Changes readFinalChanges(InputStream source, References<GraphContent> references) {
        var entries = new ArrayList<GraphEntry>();
        var blobs = readBlobs(source, entries, references != null);
        var names = new Names();
        var sets = readAll(blobs, names::readTriples);
        var changes = new Changes();
        var created = new LinkedHashMap<Node, Changes.Created>();
        var bytes = new HashMap<Node, byte[]>();
        for (int i = 0; i < entries.size(); i++) {
            var entry = entries.get(i);
            var name = Changes.key(entry.name());
            var deletions = sets.get(2 * i);
            var additions = sets.get(2 * i + 1);
            if (changes.graphs().containsKey(name) || created.containsKey(name) || additions.stream().anyMatch(deletions::contains)) {
                throw new VersionException(Code.INVALID, "The changes contain a graph two times, or they add and delete the same statement.");
            }
            if (entry.kind() == REFERENCE) {
                changes.adopt(name, references.find(name, entry.statements()));
                continue;
            }
            if (entry.kind() == REFERENCE_TO_REPLACEMENT) {
                references.replace(changes, name, entry.deletions(), entry.statements());
                continue;
            }
            if (entry.kind() != CHANGE) {
                if (entry.kind() == NEW && !deletions.isEmpty()) {
                    throw new VersionException(Code.INVALID, "The new graph " + name + " has no base, thus it cannot delete statements.");
                }
                if (entry.kind() == NEW) {
                    bytes.put(name, blobs.get(2 * i + 1));
                }
                created.put(name, new Changes.Created(entry.base() == null ? null : Changes.key(entry.base()), new GraphChange(additions, deletions)));
                continue;
            }
            changes.put(name, new GraphChange(Collections.unmodifiableSet(additions), Collections.unmodifiableSet(deletions)),
                    new Changes.Blobs(blobs.get(2 * i + 1), blobs.get(2 * i)));
        }
        changes.createAll(created, bytes);
        return changes;
    }

    private static List<Set<Triple>> readAll(List<byte[]> blobs, Function<byte[], Set<Triple>> reader) {
        var sets = new ArrayList<Set<Triple>>(Collections.nCopies(blobs.size(), null));
        try {
            forEach(blobs.size(), blobs.stream().mapToLong(blob -> blob.length).sum() > 50_000, i -> sets.set(i, blobs.get(i) == NOTHING ? new HashSet<>() : reader.apply(blobs.get(i))));
        } catch (UncheckedIOException | RiotException e) {
            throw new VersionException(Code.INVALID, "The changes in the binary format are not complete: " + e.getMessage());
        }
        return sets;
    }

    /**
     * Read the entries of the graphs, and two blobs for each of them.
     *
     * @param permitsReferences if false, the changes must contain all triples
     */
    private static List<byte[]> readBlobs(InputStream source, List<GraphEntry> entries, boolean permitsReferences) {
        var blobs = new ArrayList<byte[]>();
        try {
            var in = new DataInputStream(new BufferedInputStream(source));
            int format = in.readInt();
            if (format == CHANGES_WITH_REFERENCES && !permitsReferences) {
                throw new VersionException(Code.INVALID, "Only the merge of a service can refer to the graphs of a different commit.");
            }
            if (format != CHANGES && format != CHANGES_WITH_NEW && format != CHANGES_WITH_REFERENCES) {
                throw new VersionException(Code.INVALID, "The request does not contain changes in the binary format.");
            }
            for (int graphs = in.readInt(); graphs > 0; graphs--) {
                var name = readName(in);
                int kind = format == CHANGES ? CHANGE : in.readByte();
                if (kind < CHANGE || kind > (format == CHANGES_WITH_REFERENCES ? REFERENCE_TO_REPLACEMENT : NEW_WITH_BASE)) {
                    throw new VersionException(Code.INVALID, "The changes in the binary format have an unknown entry for the graph " + name + ".");
                }
                var entry = new GraphEntry(name, kind, kind == NEW_WITH_BASE ? readName(in) : null, kind >= REFERENCE ? in.readInt() : 0, kind == REFERENCE_TO_REPLACEMENT ? in.readInt() : 0);
                entries.add(entry);
                var deletions = readBytes(in);
                var additions = readBytes(in);
                blobs.add(entry.isReference() ? NOTHING : deletions);
                blobs.add(entry.isReference() ? NOTHING : additions);
            }
        } catch (IOException e) {
            throw new VersionException(Code.INVALID, "The changes in the binary format are not complete: " + e.getMessage());
        }
        return blobs;
    }

    private static Node readName(DataInputStream in) throws IOException {
        return NodeFactory.createURI(new String(readBytes(in), StandardCharsets.UTF_8));
    }

    private static byte[] readBytes(DataInputStream in) throws IOException {
        int length = in.readInt();
        // The method reads only the bytes that exist. Thus an incorrect length does not use much memory.
        var bytes = length < 0 ? new byte[0] : in.readNBytes(length);
        if (bytes.length != length) {
            throw new EOFException("The end is missing.");
        }
        return bytes;
    }

    /**
     * Write the triples and read them again. Some values are possible in memory but not in RDF. After a restart,
     * such a commit would be different.
     */
    public static byte[] writeChecked(Set<Triple> triples) {
        var blob = write(triples.stream());
        boolean same;
        try {
            same = triples.stream().allMatch(Blobs::isCorrect) && readTriples(blob).equals(triples);
        } catch (RuntimeException e) {
            same = false;
        }
        if (!same) {
            throw incorrect();
        }
        return blob;
    }

    /** Test triples that come from a blob. Thus the format can contain them, but the characters of a name can be incorrect. */
    public static void requireCorrect(Stream<Triple> triples) {
        if (!triples.allMatch(Blobs::isCorrect)) {
            throw incorrect();
        }
    }

    /**
     * Test all new statements before other users can read them. This does not write the usual values, thus it is much faster than
     * {@link #writeChecked}.
     */
    // [impl->dsn~background-saving~2]
    public static void requireCorrect(Changes changes) {
        Consumer<Stream<Triple>> test = triples -> {
            var unusual = triples.peek(triple -> {
                if (!isCorrect(triple)) {
                    throw incorrect();
                }
            }).filter(triple -> !isUsual(triple.getObject())).collect(Collectors.toSet());
            if (!unusual.isEmpty()) {
                writeChecked(unusual);
            }
        };
        if (changes.isLarge()) {
            GraphTasks.forEach(changes.newStatements(), test);
        } else {
            changes.newStatements().forEach(test);
        }
    }

    /** Only the format can tell if it keeps the other values, for example half of a character that needs two codes. */
    private static boolean isUsual(Node object) {
        if (!object.isLiteral()) {
            return !object.isTripleTerm();
        }
        var text = object.getLiteralLexicalForm();
        for (int i = 0; i < text.length(); i++) {
            if (Character.isSurrogate(text.charAt(i))) {
                return false;
            }
        }
        return object.getLiteralLanguage().isEmpty();
    }

    private static VersionException incorrect() {
        return new VersionException(Code.INVALID, "The change contains an IRI, a literal or a language tag that is not correct RDF.");
    }

    private static boolean isCorrect(Triple triple) {
        return isCorrect(triple.getSubject()) && isCorrect(triple.getPredicate()) && isCorrect(triple.getObject());
    }

    private static boolean hasOnlyIriCharacters(String iri) {
        for (int i = 0; i < iri.length(); i++) {
            char c = iri.charAt(i);
            if (c < NOT_IN_IRI.length && NOT_IN_IRI[c]) {
                return false;
            }
        }
        return true;
    }

    private static boolean[] notInIri() {
        var characters = new boolean[128];
        Arrays.fill(characters, 0, ' ' + 1, true);
        "<>\"{}|\\^`".chars().forEach(c -> characters[c] = true);
        return characters;
    }

    private static boolean isCorrect(Node node) {
        if (node.isURI()) {
            // Jena uses this form for the label of a blank node.
            return !node.getURI().startsWith("_:") && hasOnlyIriCharacters(node.getURI());
        }
        if (node.isTripleTerm()) {
            return isCorrect(node.getTriple());
        }
        if (!node.isLiteral() || node.getLiteralDatatype() == XSDDatatype.XSDstring) {
            return true;
        }
        return hasOnlyIriCharacters(node.getLiteralDatatypeURI())
                && (node.getLiteralLanguage().isEmpty() || node.getLiteralLanguage().matches("[A-Za-z]{1,8}(-[A-Za-z0-9]{1,8})*"));
    }
}
