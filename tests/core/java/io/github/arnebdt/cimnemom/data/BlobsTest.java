package io.github.arnebdt.cimnemom.data;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.luben.zstd.ZstdOutputStream;
import eu.neverblink.jelly.convert.jena.riot.JellyLanguage;
import io.github.arnebdt.cimnemom.text.TextLimits;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.GraphChange;
import io.github.arnebdt.cimnemom.version.GraphContent;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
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

    // [utest->dsn~changes-transfer~3]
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

    // [utest->dsn~changes-transfer~3]
    @Test
    void rejectsChangesThatContradictEachOther() throws IOException {
        assertThat(read(request(blob(triple(1)), blob(triple(2)))).additions()).isEqualTo(1);
        assertInvalid(() -> read(request(blob(triple(1)), blob(triple(2), triple(1)))), "add and delete the same statement");
        assertInvalid(() -> read(request(blob(), blob(triple(1)), blob(), blob(triple(2)))), "a graph two times");
    }

    // [utest->dsn~changes-transfer~3]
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
    // [utest->dsn~changes-transfer~3]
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
        assertInvalid(() -> Blobs.requireCorrect(Stream.of(triple(1), triple(space))), "not correct RDF");
        var correct = Set.of(triple(1), triple(NodeFactory.createURI("urn:ä%20b")), triple(NodeFactory.createLiteralLang("a", "de-CH")),
                triple(NodeFactory.createTripleTerm(A, A, A)));
        assertThat(Blobs.readTriples(Blobs.writeChecked(correct))).isEqualTo(correct);
        Blobs.requireCorrect(correct.stream());
    }

    private static byte[] written(Changes changes) {
        var bytes = new ByteArrayOutputStream();
        Blobs.writeChanges(changes, bytes);
        return bytes.toByteArray();
    }

    private static GraphContent content(Triple... triples) {
        return GraphContent.of(A, Set.of(triples));
    }

    // [utest->dsn~graph-references~2]
    @Test
    void aReferenceContainsOnlyTheNameAndTheNumber() {
        var large = content(triple(1), triple(2));
        var small = content(triple(3));
        var changes = new Changes();
        changes.adopt(A, large);
        changes.adopt(NodeFactory.createURI("urn:small"), small);
        changes.referTo(2);
        assertThat(changes.hasReferences()).isTrue();
        var bytes = written(changes);
        assertThat(new String(bytes, StandardCharsets.ISO_8859_1)).startsWith("CNC3");

        // The service that asked for the merge reads the statements only if it uses them.
        var reads = new AtomicInteger();
        var received = Blobs.readChanges(new ByteArrayInputStream(bytes), (name, statements) -> () -> {
            assertThat(name).isEqualTo(A);
            assertThat(statements).isEqualTo(2);
            reads.incrementAndGet();
            return large.view();
        });
        assertThat(received.isReference(A)).isTrue();
        assertThat(received.graphs().get(A).additions()).hasSize(2);
        var again = written(received);
        assertThat(reads).hasValue(0);
        assertThat(received.graphs().get(A).additions()).containsExactlyInAnyOrder(triple(1), triple(2));
        assertThat(reads).hasValue(1);

        var last = Blobs.readFinalChanges(new ByteArrayInputStream(again), (name, statements) -> large);
        assertThat(last.contents()).containsEntry(A, large);
        assertThat(last.graphs().get(NodeFactory.createURI("urn:small")).additions()).containsExactly(triple(3));

        // After a change, the receiver needs all statements.
        received.graphs().put(A, new GraphChange(Set.of(triple(1), triple(2), triple(4)), Set.of()));
        assertThat(received.isReference(A)).isFalse();
        assertThat(received.hasReferences()).isFalse();
        assertThat(Blobs.readChanges(new ByteArrayInputStream(written(received))).graphs().get(A).additions()).hasSize(3);
    }

    // [utest->dsn~name-growth~3]
    @Test
    void allGraphsOfARequestShareTheLimitForNames() {
        var normal = TextLimits.current();
        TextLimits.configure(new TextLimits(10, 30_000, 3, 200_000, 20_000, 10, 100, Duration.ofSeconds(30), 1 << 20));
        try {
            assertThat(read(written(longNames(1))).additions()).isEqualTo(15);
            var many = written(longNames(40));
            assertInvalid(() -> read(many), "access.max-name-growth");
            // The changes of the store have no limit, because it accepted them already.
            assertThat(Blobs.readChanges(new ByteArrayInputStream(many)).additions()).isEqualTo(600);
        } finally {
            TextLimits.configure(normal);
        }
    }

    private static Changes longNames(int graphs) {
        var changes = new Changes();
        for (int i = 0; i < 15 * graphs; i++) {
            changes.in(NodeFactory.createURI("urn:g" + i / 15)).add(Triple.create(NodeFactory.createURI("urn:" + "x".repeat(2000) + "#" + i), A, A));
        }
        return changes;
    }

    // [utest->dsn~graph-references~2]
    @Test
    void onlyAReaderThatKnowsTheCommitAcceptsAReference() {
        var changes = new Changes();
        changes.adopt(A, content(triple(1)));
        changes.referTo(1);
        var bytes = written(changes);
        assertInvalid(() -> read(bytes), "Only the merge of a service can refer to the graphs of a different commit.");
        // The older format has no references.
        var old = bytes.clone();
        old[3] = '2';
        assertInvalid(() -> Blobs.readFinalChanges(new ByteArrayInputStream(old), (name, statements) -> content(triple(1))), "unknown entry for the graph");
    }
}
