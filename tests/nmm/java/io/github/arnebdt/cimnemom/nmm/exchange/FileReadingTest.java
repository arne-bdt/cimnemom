package io.github.arnebdt.cimnemom.nmm.exchange;

import io.github.arnebdt.cimnemom.nmm.CimXmlTest;
import io.github.arnebdt.cimnemom.nmm.model.CimXml;
import io.github.arnebdt.cimnemom.nmm.model.CimXml.Header;
import io.github.arnebdt.cimnemom.nmm.model.SchemasTest;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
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
        var reading = new FileReading(imports, memory, memory / 8, threads, Duration.ofMillis(200));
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
        try (var place = reading.enter()) {
            var target = place.files(CIM_XML);
            for (int i = 0; i < texts.size(); i++) {
                target.xml(i + ".xml", stream(texts.get(i)));
            }
            return place.finish(headers -> new ModelLinks(headers, id -> false));
        }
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

    // [utest->dsn~import-problems~2]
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

    // [utest->dsn~import-problems~2]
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
        assertThat(CIM_XML.header(stream(difference))).contains(expected).contains(Header.of(CIM_XML.read(stream(difference))));
        // The rest of the file is not important.
        assertThat(CIM_XML.header(stream(difference.substring(0, difference.indexOf("<dm:reverseDifferences") + 60)))).contains(expected);
        assertThat(CIM_XML.header(stream(full(1)))).contains(new Header("urn:uuid:" + id(1), false, List.of()));
        assertThat(CIM_XML.header(stream("text"))).isEmpty();
        assertThat(CIM_XML.header(stream(""))).isEmpty();
    }

    // [utest->dsn~import-reading~2]
    @Test
    void aHeaderCanContinueAfterTheDifferences() throws Exception {
        var supersedes = "<md:Model.Supersedes rdf:resource=\"urn:uuid:" + CimXmlTest.M1 + "\"/>";
        var late = CimXmlTest.difference(CimXmlTest.M2, CimXmlTest.M1, "a", "b").replace(supersedes, "").replace("</dm:DifferenceModel>", supersedes + "</dm:DifferenceModel>");
        assertThat(CIM_XML.header(stream(late)).orElseThrow().supersedes()).isEmpty();
        var texts = many(30);
        texts.add(late);
        texts.add(CimXmlTest.full(CimXmlTest.M1, "a", false));
        var received = read(reading(1, MUCH, 2), texts);
        assertThat(received.models()).hasSize(32).doesNotContainNull();
        assertThat(Header.of(received.models().get(30)).supersedes()).containsExactly("urn:uuid:" + CimXmlTest.M1);
    }

    // [utest->dsn~import-links~1]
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
        var reading = new FileReading(4, 20_000, 2_500, 3, Duration.ofMinutes(1));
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
        var place = reading.enter();
        place.files(CIM_XML).xml("a.xml", stream(full(1)));
        place.finish(headers -> new ModelLinks(headers, id -> false));
        assertThatThrownBy(reading::enter).isInstanceOfSatisfying(VersionException.class, e -> assertThat(e.code()).isEqualTo(Code.BUSY));
        place.close();
        reading.enter().close();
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
            try (var place = reading.enter()) {
                place.files(CIM_XML).xml("a.xml", stream(full(1)));
                place.files(CIM_XML).xml("b.xml", broken);
            }
        }).isInstanceOf(IOException.class);
        assertThat(reading.usedMemory()).isZero();
        assertThat(reading.freePlaces()).isEqualTo(1);
    }
}
