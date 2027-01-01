package io.github.arnebdt.cimnemom.nmm.exchange;

import io.github.arnebdt.cimnemom.nmm.CimXmlTest;
import io.github.arnebdt.cimnemom.nmm.model.CimXml;
import io.github.arnebdt.cimnemom.nmm.model.CimXml.Header;
import io.github.arnebdt.cimnemom.nmm.model.SchemasTest;
import io.github.arnebdt.cimnemom.text.RequestTexts;
import io.github.arnebdt.cimnemom.text.TextLimitException;
import io.github.arnebdt.cimnemom.text.TextLimits;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import eu.neverblink.jelly.convert.jena.riot.JellyLanguage;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.riot.RDFWriter;
import org.apache.jena.sparql.core.DatasetGraphFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

@Timeout(60)
class FileReadingTest {

    private static final CimXml CIM_XML = new CimXml(SchemasTest.read("small"));
    private static final long MUCH = 100_000_000;
    private final List<FileReading> open = new ArrayList<>();

    private FileReading reading(int imports, long memory, int threads) {
        var reading = new FileReading(imports, 1, memory, memory / 8, threads, 3, Duration.ofMillis(200));
        open.add(reading);
        return reading;
    }

    @AfterEach
    void close() {
        open.forEach(FileReading::close);
    }

    private static String id(int number) {
        return new UUID(0x4000, 0x8000000000000000L | number).toString();
    }

    private static String full(int number) {
        return CimXmlTest.full(id(number), "name " + number, false);
    }

    private static InputStream stream(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }

    private static FileReading.Received read(FileReading reading, List<String> texts) throws IOException {
        try (var place = reading.enter(null, "the import")) {
            var target = place.files(CIM_XML);
            for (int i = 0; i < texts.size(); i++) {
                target.xml(i + ".xml", stream(texts.get(i)));
            }
            return place.finish(headers -> new ModelLinks(headers, id -> false));
        }
    }

    private static Optional<Header> header(InputStream in) {
        return CIM_XML.header(in, new RequestTexts("the import"));
    }

    private static List<String> many(int count) {
        var texts = new ArrayList<String>();
        for (int i = 0; i < count; i++) {
            texts.add(full(i));
        }
        return texts;
    }

    // [utest->dsn~import-reading~2]
    @Test
    void theNumberOfThreadsAndTheMemoryHaveNoEffectOnTheResult() throws Exception {
        var texts = many(40);
        // With the smallest limit, the thread of the request reads each file as a stream.
        for (var reading : List.of(reading(1, MUCH, 1), reading(1, MUCH, 8), reading(1, 1, 8), reading(1, 8_000, 2))) {
            var received = read(reading, texts);
            assertThat(received.files()).isEqualTo(40);
            for (int i = 0; i < texts.size(); i++) {
                assertThat(received.names().get(i)).isEqualTo(i + ".xml");
                var expected = CIM_XML.read(stream(texts.get(i)));
                assertThat(received.models().get(i).getBody().isIsomorphicWith(expected.getBody())).isTrue();
                assertThat(received.models().get(i).getModelHeader().isIsomorphicWith(expected.getModelHeader())).isTrue();
            }
            assertThat(reading.usedMemory()).isZero();
            assertThat(reading.freePlaces()).isEqualTo(1);
        }
    }

    // [utest->dsn~import-problems~3]
    @Test
    void anIncorrectFileDoesNotStopTheOthers() {
        var texts = many(150);
        for (int i : List.of(3, 70, 149)) {
            texts.set(i, texts.get(i).replace("</rdf:RDF>", ""));
        }
        var reading = reading(1, MUCH, 4);
        var error = catchThrowableOfType(VersionException.class, () -> read(reading, texts));
        assertThat(error.code()).isEqualTo(Code.INVALID);
        assertThat(error).hasMessageStartingWith("3 of 150 files have a problem. The first one is 3.xml: ");
        assertThat(error.fileProblems()).extracting(VersionException.FileProblem::file).containsExactly("3.xml", "70.xml", "149.xml");
        assertThat(error.fileProblems()).extracting(VersionException.FileProblem::model).containsExactly("urn:uuid:" + id(3), "urn:uuid:" + id(70), "urn:uuid:" + id(149));
        assertThat(reading.usedMemory()).isZero();
        assertThat(reading.freePlaces()).isEqualTo(1);
    }

    // [utest->dsn~import-problems~3]
    @Test
    void oneFileKeepsItsError() {
        var error = catchThrowableOfType(VersionException.class, () -> read(reading(1, MUCH, 1), List.of("text")));
        assertThat(error.fileProblems()).isEmpty();
    }

    // [utest->dsn~import-reading~2]
    @Test
    void theStartOfAFileContainsTheHeader() {
        var difference = CimXmlTest.difference(CimXmlTest.M2, CimXmlTest.M1, "a", "b");
        var expected = new Header("urn:uuid:" + CimXmlTest.M2, true, List.of("urn:uuid:" + CimXmlTest.M1));
        assertThat(header(stream(difference))).contains(expected).contains(Header.of(CIM_XML.read(stream(difference))));
        // The rest of the file is not important.
        assertThat(header(stream(difference.substring(0, difference.indexOf("<dm:reverseDifferences") + 60)))).contains(expected);
        assertThat(header(stream(full(1)))).contains(new Header("urn:uuid:" + id(1), false, List.of()));
        assertThat(header(stream("text"))).isEmpty();
        assertThat(header(stream(""))).isEmpty();
    }

    // [utest->dsn~import-reading~2]
    @Test
    void aHeaderCanContinueAfterTheDifferences() throws Exception {
        var supersedes = "<md:Model.Supersedes rdf:resource=\"urn:uuid:" + CimXmlTest.M1 + "\"/>";
        var late = CimXmlTest.difference(CimXmlTest.M2, CimXmlTest.M1, "a", "b").replace(supersedes, "").replace("</dm:DifferenceModel>", supersedes + "</dm:DifferenceModel>");
        assertThat(header(stream(late)).orElseThrow().supersedes()).isEmpty();
        var texts = many(30);
        texts.add(late);
        texts.add(CimXmlTest.full(CimXmlTest.M1, "a", false));
        var received = read(reading(1, MUCH, 2), texts);
        assertThat(received.models()).hasSize(32).doesNotContainNull();
        assertThat(Header.of(received.models().get(30)).supersedes()).containsExactly("urn:uuid:" + CimXmlTest.M1);
    }

    // [utest->dsn~import-links~2]
    @Test
    void anUnknownModelStopsTheReading() {
        var texts = many(200);
        texts.set(100, CimXmlTest.difference(CimXmlTest.M2, CimXmlTest.M1, "a", "b"));
        texts.set(101, CimXmlTest.difference("33333333-3333-4333-8333-333333333333", CimXmlTest.M2, "b", "c"));
        var error = catchThrowableOfType(VersionException.class, () -> read(reading(1, MUCH, 1), texts));
        assertThat(error.code()).isEqualTo(Code.MODEL_CONFLICT);
        assertThat(error.fileProblems()).singleElement().satisfies(item -> {
            assertThat(item.file()).isEqualTo("100.xml");
            assertThat(item.message()).contains("does not know").contains(CimXmlTest.M1).contains("1 file that starts");
        });
    }

    // [utest->dsn~import-reading~2]
    @Test
    void manyImportsWithLittleMemoryDoNotStopEachOther() throws Exception {
        var texts = many(12);
        var reading = new FileReading(4, 4, 20_000, 2_500, 3, 3, Duration.ofMinutes(1));
        open.add(reading);
        try (var threads = Executors.newFixedThreadPool(8)) {
            var results = threads.invokeAll(Collections.nCopies(24, (Callable<FileReading.Received>) () -> read(reading, texts)));
            for (var result : results) {
                assertThat(result.get().models()).hasSize(12);
            }
        }
        assertThat(reading.usedMemory()).isZero();
        assertThat(reading.freePlaces()).isEqualTo(4);
    }

    // [utest->dsn~import-reading~2]
    @Test
    void theNumberOfThreadsDoesNotChangeTheResult() throws Exception {
        var texts = many(100);
        for (int threads : new int[] {1, 2, 64}) {
            var received = read(reading(1, MUCH, threads), texts);
            assertThat(received.names()).isEqualTo(IntStream.range(0, 100).mapToObj(i -> i + ".xml").toList());
            assertThat(received.models().stream().map(model -> Header.of(model).model()).toList()).isEqualTo(IntStream.range(0, 100).mapToObj(i -> "urn:uuid:" + id(i)).toList());
        }
    }

    // [utest->dsn~import-reading~2]
    @Test
    void onlyTheOldestImportContinuesWithAFullMemory() throws Exception {
        var memory = new ImportMemory(100);
        long first = memory.start();
        long second = memory.start();
        memory.add(second, 60);
        // The oldest import can be larger than the limit.
        memory.add(first, 500);
        var isAdded = new CountDownLatch(1);
        var other = Thread.ofVirtual().start(() -> {
            memory.add(second, 10);
            isAdded.countDown();
        });
        assertThat(isAdded.await(100, TimeUnit.MILLISECONDS)).isFalse();
        memory.end(first);
        assertThat(isAdded.await(10, TimeUnit.SECONDS)).isTrue();
        other.join();
        memory.end(second);
        assertThat(memory.used()).isZero();
    }

    // [utest->dsn~import-reading~2]
    @Test
    void anImportKeepsItsPlaceUntilItsEnd() throws Exception {
        var reading = reading(1, MUCH, 1);
        var place = reading.enter(null, "the import");
        place.files(CIM_XML).xml("a.xml", stream(full(1)));
        place.finish(headers -> new ModelLinks(headers, id -> false));
        assertThatThrownBy(() -> reading.enter(null, "the import")).isInstanceOfSatisfying(VersionException.class, e -> assertThat(e.code()).isEqualTo(Code.BUSY));
        place.close();
        reading.enter(null, "the import").close();
    }

    // [utest->dsn~import-reading~2]
    @Test
    void anInterruptedRequestReleasesItsPlace() {
        var reading = reading(1, MUCH, 1);
        var broken = new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("The client is not there.");
            }
        };
        assertThatThrownBy(() -> {
            try (var place = reading.enter(null, "the import")) {
                place.files(CIM_XML).xml("a.xml", stream(full(1)));
                place.files(CIM_XML).xml("b.xml", broken);
            }
        }).isInstanceOf(IOException.class);
        assertThat(reading.usedMemory()).isZero();
        assertThat(reading.freePlaces()).isEqualTo(1);
    }

    // [utest->dsn~import-places~1]
    @Test
    void anImportOfOneUserDoesNotStopTheOthers() throws Exception {
        var reading = reading(3, MUCH, 1);
        try (var _ = reading.enter("ada", "the import"); var _ = reading.enter("bob", "the import")) {
            assertThatThrownBy(() -> reading.enter("ada", "the import")).isInstanceOfSatisfying(VersionException.class, e -> assertThat(e.code()).isEqualTo(Code.TOO_MANY))
                    .hasMessageContaining("1 imports at the same time").hasMessageContaining("nmm.max-imports");
            // Without a login, all clients are the same user. The place that ada did not get is free.
            try (var _ = reading.enter(null, "the import")) {
                assertThatThrownBy(() -> reading.enter("eve", "the import")).isInstanceOfSatisfying(VersionException.class, e -> assertThat(e.code()).isEqualTo(Code.BUSY))
                        .hasMessageContaining("nmm.parallel-imports");
            }
            assertThat(reading.users()).isEqualTo(2);
        }
        assertThat(reading.users()).isZero();
        assertThat(reading.freePlaces()).isEqualTo(3);
        reading.enter("ada", "the import").close();
    }

    // [utest->dsn~file-limits~2]
    // [utest->dsn~import-problems~3]
    @Test
    void aFileAboveALimitIsAProblemOfThisFile() {
        var texts = many(20);
        texts.set(7, texts.get(7).replace("</rdf:RDF>", "<cim:A>".repeat(2000)));
        var reading = reading(1, MUCH, 4);
        var error = catchThrowableOfType(VersionException.class, () -> read(reading, texts));
        assertThat(error.fileProblems()).singleElement().satisfies(item -> {
            assertThat(item.file()).isEqualTo("7.xml");
            assertThat(item.message()).contains("access.max-xml-depth");
        });
        assertThat(reading.usedMemory()).isZero();
        assertThat(reading.freePlaces()).isEqualTo(1);
        // A single file keeps its status.
        assertThatThrownBy(() -> read(reading, List.of(texts.get(7)))).isInstanceOf(TextLimitException.class);
    }

    // [utest->dsn~file-limits~2]
    @Test
    void theTimeOfAllFilesStopsTheImport() {
        var texts = many(50);
        var normal = TextLimits.current();
        TextLimits.configure(new TextLimits(32, 1 << 20, 100, 1 << 20, 1 << 16, 100, 1000, Duration.ofNanos(1), 1 << 30));
        try {
            var reading = reading(1, MUCH, 2);
            assertThatThrownBy(() -> read(reading, texts)).isInstanceOfSatisfying(VersionException.class, e -> {
                assertThat(e.code()).isEqualTo(Code.TOO_LARGE);
                assertThat(e.fileProblems()).isEmpty();
            }).hasMessageContaining("access.max-read-time");
            assertThat(reading.usedMemory()).isZero();
            assertThat(reading.freePlaces()).isEqualTo(1);
        } finally {
            TextLimits.configure(normal);
        }
    }

    // [utest->dsn~import-files~1]
    @Test
    void theModelsOfAJellyFileHaveALimit() throws Exception {
        var reading = reading(1, MUCH, 1);
        for (int models : new int[] {3, 4}) {
            var data = DatasetGraphFactory.create();
            for (int i = 0; i < models; i++) {
                data.add(NodeFactory.createURI("urn:uuid:" + id(i)), NodeFactory.createURI("urn:s"), NodeFactory.createURI("urn:p"), NodeFactory.createURI("urn:o"));
            }
            var out = new ByteArrayOutputStream();
            RDFWriter.source(data).lang(JellyLanguage.JELLY).output(out);
            assertThatThrownBy(() -> {
                try (var place = reading.enter(null, "the import")) {
                    place.files(CIM_XML).jelly("a.jelly", new ByteArrayInputStream(out.toByteArray()));
                    place.finish(headers -> new ModelLinks(headers, id -> false));
                }
            }).isInstanceOf(VersionException.class).satisfies(e -> assertThat(e.getMessage().contains("nmm.max-import-files")).isEqualTo(models == 4));
            assertThat(reading.freePlaces()).isEqualTo(1);
        }
    }

    // [utest->dsn~request-limits~4]
    @Test
    void theStartOfALargeBodyCountsInTheMemoryOfTheImports() throws Exception {
        var reading = reading(1, MUCH, 1);
        try (var kept = reading.keep()) {
            assertThat(kept.read(new ByteArrayInputStream(new byte[1000]), 5000, 1000)).hasSize(1000);
            assertThat(reading.usedMemory()).isZero();
        }
        try (var kept = reading.keep()) {
            var in = new ByteArrayInputStream(new byte[200_000]);
            assertThat(kept.read(in, 150_000, 1000)).hasSize(150_000);
            assertThat(in.available()).isEqualTo(50_000);
            assertThat(kept.isComplete()).isFalse();
            assertThat(reading.usedMemory()).isEqualTo(150_000);
        }
        assertThat(reading.usedMemory()).isZero();
        try (var kept = reading.keep()) {
            kept.read(new ByteArrayInputStream(new byte[100_000]), 150_000, 1000);
            assertThat(kept.isComplete()).isTrue();
        }
    }

    // [utest->dsn~request-limits~4]
    @Test
    void aBodyDoesNotWaitForTheMemoryOfTheImports() throws Exception {
        var reading = reading(1, 100_000, 1);
        try (var place = reading.enter(null, "the import")) {
            place.files(CIM_XML).xml("a.xml", stream(full(1) + "<!--" + "x".repeat(95_000) + "-->"));
            long used = reading.usedMemory();
            try (var kept = reading.keep()) {
                var in = new ByteArrayInputStream(new byte[200_000]);
                var start = kept.read(in, 150_000, 1000);
                assertThat(start.length).isLessThan(150_000);
                assertThat(start.length + in.available()).isEqualTo(200_000);
                assertThat(kept.isComplete()).isFalse();
            }
            assertThat(reading.usedMemory()).isEqualTo(used);
        }
        assertThat(reading.usedMemory()).isZero();
    }
}
