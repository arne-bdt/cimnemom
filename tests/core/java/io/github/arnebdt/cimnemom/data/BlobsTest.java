package io.github.arnebdt.cimnemom.data;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.luben.zstd.ZstdOutputStream;
import eu.neverblink.jelly.convert.jena.riot.JellyLanguage;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.apache.jena.datatypes.TypeMapper;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.riot.system.StreamRDFWriter;
import org.apache.jena.sparql.core.Quad;
import org.junit.jupiter.api.Test;

class BlobsTest {

    private static final Node A = NodeFactory.createURI("urn:a");
    private static final int CHANGES = 0x434e4331;

    private static Triple triple(Node object) {
        return Triple.create(A, A, object);
    }

    private static Triple triple(int number) {
        return triple(NodeFactory.createLiteralString("value " + number));
    }

    private static byte[] blob(Triple... triples) {
        return Blobs.write(Arrays.stream(triples));
    }

    /** Changes of the graph "urn:g" with blobs that can be incorrect. */
    private static byte[] request(byte[]... blobs) throws IOException {
        var bytes = new ByteArrayOutputStream();
        var out = new DataOutputStream(bytes);
        out.writeInt(CHANGES);
        out.writeInt(blobs.length / 2);
        for (int i = 0; i < blobs.length; i++) {
            if (i % 2 == 0) {
                out.writeInt(5);
                out.writeBytes("urn:g");
            }
            out.writeInt(blobs[i].length);
            out.write(blobs[i]);
        }
        return bytes.toByteArray();
    }

    private static Changes read(byte[] request) {
        return Blobs.readFinalChanges(new ByteArrayInputStream(request));
    }

    private static void assertInvalid(org.assertj.core.api.ThrowableAssert.ThrowingCallable action, String message) {
        assertThatThrownBy(action).isInstanceOfSatisfying(VersionException.class, e -> assertThat(e.code()).isEqualTo(Code.INVALID))
                .hasMessageContaining(message);
    }

    // [utest->dsn~changes-transfer~2]
    @Test
    void theTransferKeepsAllKindsOfTerms() throws IOException {
        var changes = new Changes();
        var blank = NodeFactory.createBlankNode("b1");
        var terms = List.of(blank, NodeFactory.createLiteralLang("Netz", "de"), NodeFactory.createLiteralDirLang("grid", "en", "ltr"),
                NodeFactory.createLiteralDT("1.50", TypeMapper.getInstance().getSafeTypeByName("urn:type")), NodeFactory.createTripleTerm(blank, A, A));
        terms.forEach(term -> changes.in(A).add(triple(term)));
        changes.in(Quad.defaultGraphIRI).delete(triple(1));
        var bytes = new ByteArrayOutputStream();
        Blobs.writeChanges(changes, bytes);
        for (var read : List.of(read(bytes.toByteArray()), Blobs.readChanges(new ByteArrayInputStream(bytes.toByteArray())))) {
            assertThat(read.graphs()).hasSize(2);
            assertThat(read.in(A).additions()).isEqualTo(changes.in(A).additions());
            assertThat(read.in(A).deletions()).isEmpty();
            assertThat(read.in(Quad.defaultGraphIRI).deletions()).containsExactly(triple(1));
        }
    }

    // [utest->dsn~changes-transfer~2]
    @Test
    void rejectsChangesThatContradictEachOther() throws IOException {
        assertThat(read(request(blob(triple(1)), blob(triple(2)))).additions()).isEqualTo(1);
        assertInvalid(() -> read(request(blob(triple(1)), blob(triple(2), triple(1)))), "add and delete the same statement");
        assertInvalid(() -> read(request(blob(), blob(triple(1)), blob(), blob(triple(2)))), "a graph two times");
    }

    // [utest->dsn~changes-transfer~2]
    @Test
    void rejectsIncompleteOrDamagedChanges() throws IOException {
        var correct = request(blob(triple(1)), blob(triple(2)));
        for (int length = 0; length < correct.length; length++) {
            var part = Arrays.copyOf(correct, length);
            assertInvalid(() -> read(part), "not complete");
        }
        var other = correct.clone();
        // The last byte is the version of the format, and two versions exist.
        other[2]++;
        assertInvalid(() -> read(other), "does not contain changes in the binary format");
        // The length of the name is negative, or much larger than the request.
        for (byte first : new byte[] {-1, 127}) {
            var length = correct.clone();
            length[8] = first;
            assertInvalid(() -> read(length), "The end is missing");
        }
        assertInvalid(() -> read(request("no Zstandard".getBytes(StandardCharsets.UTF_8), blob())), "not complete");
        assertInvalid(() -> read(request(compressed(out -> out.write("no Jelly".getBytes(StandardCharsets.UTF_8))), blob())), "not complete");
        assertInvalid(() -> read(request(compressed(out -> {
            var writer = StreamRDFWriter.getWriterStream(out, JellyLanguage.JELLY);
            writer.start();
            writer.quad(Quad.create(A, triple(1)));
            writer.finish();
        }), blob())), "quads");
    }

    /** The service reads large changes with more than one thread. */
    // [utest->dsn~changes-transfer~2]
    @Test
    void rejectsDamagedLargeChanges() throws IOException {
        var random = new java.util.Random(1);
        var large = Blobs.write(java.util.stream.Stream.generate(() -> triple(NodeFactory.createLiteralString(Long.toHexString(random.nextLong())))).limit(10_000));
        assertThat(large.length).isGreaterThan(50_000);
        assertThat(read(request(blob(), large)).additions()).isEqualTo(10_000);
        var damaged = Arrays.copyOf(large, large.length - 100);
        assertInvalid(() -> read(request(blob(), damaged)), "not complete");
    }

    private interface Content {
        void write(ZstdOutputStream out) throws IOException;
    }

    private static byte[] compressed(Content content) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var out = new ZstdOutputStream(bytes)) {
            content.write(out);
        }
        return bytes.toByteArray();
    }

    /** A query can make such values. After a restart or an export, nobody could read them. */
    // [utest->dsn~jelly-blobs~1]
    @Test
    void rejectsValuesThatAreNotCorrectRdf() {
        var space = NodeFactory.createURI("urn:a b");
        var type = TypeMapper.getInstance().getSafeTypeByName("urn:a>b");
        for (var incorrect : List.of(triple(space), Triple.create(space, A, A), Triple.create(A, NodeFactory.createURI("urn:\u0001"), A), triple(NodeFactory.createURI("_:b")),
                triple(NodeFactory.createLiteralLang("a", "e n")), triple(NodeFactory.createLiteralString("\uD800")),
                triple(NodeFactory.createLiteralDT("a", type)), triple(NodeFactory.createTripleTerm(A, A, space)),
                triple(NodeFactory.createTripleTerm(A, A, NodeFactory.createTripleTerm(space, A, A))))) {
            assertInvalid(() -> Blobs.writeChecked(Set.of(triple(1), incorrect)), "not correct RDF");
        }
        assertInvalid(() -> Blobs.requireCorrect(Set.of(triple(1), triple(space))), "not correct RDF");
        var correct = Set.of(triple(1), triple(NodeFactory.createURI("urn:ä%20b")), triple(NodeFactory.createLiteralLang("a", "de-CH")),
                triple(NodeFactory.createTripleTerm(A, A, A)));
        assertThat(Blobs.readTriples(Blobs.writeChecked(correct))).isEqualTo(correct);
        Blobs.requireCorrect(correct);
    }
}
