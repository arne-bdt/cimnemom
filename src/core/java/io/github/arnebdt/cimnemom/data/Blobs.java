package io.github.arnebdt.cimnemom.data;

import com.github.luben.zstd.ZstdInputStream;
import com.github.luben.zstd.ZstdOutputStream;
import eu.neverblink.jelly.convert.jena.riot.JellyLanguage;
import io.github.arnebdt.cimnemom.version.Changes;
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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Stream;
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

    private static void read(byte[] blob, NodePool pool, Consumer<Triple> target) {
        try (var in = new ZstdInputStream(new ByteArrayInputStream(blob))) {
            JellyTriples.read(in, pool, target);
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

    /** Write all changes for the transfer to a different service. */
    // [impl->dsn~changes-transfer~1]
    public static void writeChanges(Changes changes, OutputStream target) {
        try {
            var out = new DataOutputStream(target);
            out.writeInt(CHANGES);
            out.writeInt(changes.graphs().size());
            for (var graph : changes.graphs().entrySet()) {
                writeBytes(out, graph.getKey().toString().getBytes(StandardCharsets.UTF_8));
                writeBytes(out, write(graph.getValue().deletions().stream()));
                writeBytes(out, write(graph.getValue().additions().stream()));
            }
            out.flush();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void writeBytes(DataOutputStream out, byte[] bytes) throws IOException {
        out.writeInt(bytes.length);
        out.write(bytes);
    }

    public static Changes readChanges(InputStream source) {
        var changes = new Changes();
        try {
            var in = new DataInputStream(new BufferedInputStream(source));
            if (in.readInt() != CHANGES) {
                throw new VersionException(Code.INVALID, "The request does not contain changes in the binary format.");
            }
            for (int graphs = in.readInt(); graphs > 0; graphs--) {
                var change = changes.in(NodeFactory.createURI(new String(readBytes(in), StandardCharsets.UTF_8)));
                readTriples(readBytes(in)).forEach(change::delete);
                readTriples(readBytes(in)).forEach(change::add);
            }
        } catch (IOException | RiotException e) {
            throw new VersionException(Code.INVALID, "The changes in the binary format are not complete: " + e.getMessage());
        }
        return changes;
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
            throw new VersionException(Code.INVALID, "The change contains an IRI, a literal or a language tag that is not correct RDF.");
        }
        return blob;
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
        return !node.isLiteral() || node.getLiteralLanguage().isEmpty()
                || node.getLiteralLanguage().matches("[A-Za-z]{1,8}(-[A-Za-z0-9]{1,8})*");
    }
}
