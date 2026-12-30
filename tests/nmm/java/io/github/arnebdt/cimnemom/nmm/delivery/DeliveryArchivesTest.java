package io.github.arnebdt.cimnemom.nmm.delivery;

import io.github.arnebdt.cimnemom.data.Database;
import io.github.arnebdt.cimnemom.data.Sql;
import io.github.arnebdt.cimnemom.nmm.config.TestSettings;
import io.github.arnebdt.cimnemom.nmm.delivery.FileResult.Result;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Two services with one database. Each test has its own archive. */
class DeliveryArchivesTest {

    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");
    private static final String NORTH = "http://example.org/north";
    private static final String T0 = "2026-01-01T00:00:00Z";
    private static final String T1 = "2026-01-01T01:00:00Z";
    private static final String T2 = "2026-01-01T02:00:00Z";
    private static final String EARLY = "2025-12-31T18:00:00Z";
    private static final String LATER = "2025-12-31T19:00:00Z";
    private static final Reading ALL = new Reading() {
        @Override
        public boolean canRead(String authority, String profile) {
            return true;
        }

        @Override
        public String user() {
            return null;
        }
    };
    private static final Writing EVERYTHING = (authority, profile) -> { };

    private static Database database;
    private static Database otherDatabase;
    private static DeliveryArchives service;
    private static DeliveryArchives other;
    private static final SimpleMeterRegistry METERS = new SimpleMeterRegistry();
    private DeliveryArchive archive;

    private static Database open() {
        return Database.open(Database.Settings.of(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword(), 6), "nmm").orElseThrow();
    }

    private static DeliveryArchives service(Database database, String... more) {
        var settings = new HashMap<>(Map.of("nmm.archive.threads", "3", "nmm.archive.memory", "40MB", "nmm.archive.profiles.EQ", "EquipmentCore", "nmm.archive.profiles.SSH",
                "SteadyStateHypothesis", "nmm.archive.profiles.TP", "Topology", "nmm.archive.profiles.EQBD", "EquipmentBoundary", "nmm.archive.structural-profiles", "EQ,EQBD",
                "nmm.archive.upload-wait", "20s"));
        for (int i = 0; i < more.length; i += 2) {
            settings.put("nmm.archive." + more[i], more[i + 1]);
        }
        return new DeliveryArchives(database, TestSettings.with(settings).archive(), METERS);
    }

    @BeforeAll
    static void start() {
        POSTGRES.start();
        database = open();
        otherDatabase = open();
        service = service(database);
        other = service(otherDatabase);
    }

    @AfterAll
    static void stop() {
        service.close();
        other.close();
        database.close();
        otherDatabase.close();
        POSTGRES.stop();
    }

    @BeforeEach
    void makeArchive() {
        archive = service.put("a" + UUID.randomUUID(), List.of("EQ", "SSH", "TP"), Duration.ofHours(1));
    }

    private List<FileResult> send(DeliveryArchives target, UUID run, String... files) throws IOException {
        return target.upload(archive, run, null, EVERYTHING, receiver -> {
            for (var file : files) {
                receiver.xml(null, new ByteArrayInputStream(Files.bytes(file)));
            }
        });
    }

    private UUID load(DeliveryArchives target, String... files) throws IOException {
        var run = target.start(archive, "anna", null);
        send(target, run, files);
        target.end(archive, run, files.length);
        return run;
    }

    private UUID load(String... files) throws IOException {
        return load(service, files);
    }

    private static String eq(String id, String data) {
        return Files.full(id, NORTH, "EQ", "2025-01-01T00:00:00Z", EARLY, data);
    }

    private static String[] hour(String prefix, String time, String created, String eq) {
        return new String[]{Files.full(prefix + "s", NORTH, "SSH", time, created, prefix, eq), Files.full(prefix + "t", NORTH, "TP", time, created, prefix, eq, prefix + "s")};
    }

    private static String[] join(String[]... parts) {
        return Arrays.stream(parts).flatMap(Arrays::stream).toArray(String[]::new);
    }

    private List<Sets.Set> sets() {
        return service.sets(archive, Instant.parse(T0), Instant.parse("2026-01-08T00:00:00Z"), null, ALL);
    }

    private List<String> states() {
        return sets().stream().map(set -> set.start() + " " + set.status() + (set.isApplied() ? " applies" : "") + (set.isOlder() ? " older" : "")).toList();
    }

    private static int count(String table, DeliveryArchive archive) {
        return database.read(connection -> Sql.query(connection, "SELECT count(*) FROM " + table + " WHERE archive = ?", row -> row.getInt(1), archive.id())).getFirst();
    }

    private static byte[] read(DeliveryArchives target, DeliveryArchive archive, long model) throws IOException {
        var out = new ByteArrayOutputStream();
        target.write(null, target.original(archive, model, ALL), () -> out);
        return out.toByteArray();
    }

    private static void assertError(org.assertj.core.api.ThrowableAssert.ThrowingCallable action, Code code, String message) {
        assertThatThrownBy(action).isInstanceOfSatisfying(VersionException.class, e -> assertThat(e.code()).isEqualTo(code)).hasMessageContaining(message);
    }

    // [utest->dsn~archive-runs~1]
    // [utest->dsn~archive-sets~1]
    @Test
    void makesSetsAtTheEndOfAnImport() throws Exception {
        load(eq("e", "1"));
        assertThat(sets()).isEmpty();
        var run = service.start(archive, "anna", "1D");
        assertThat(send(service, run, hour("a", T0, EARLY, "e"))).extracting(FileResult::result).containsExactly(Result.NEW, Result.NEW);
        assertThat(sets()).isEmpty();
        assertError(() -> service.end(archive, run, 3), Code.INVALID, "has 2 files, and not 3");
        service.end(archive, run, 2);
        // The client did not get the first answer.
        service.end(archive, run, 2);
        assertError(() -> service.fail(archive, run, "x"), Code.EXISTS, "COMPLETE");
        assertError(() -> send(service, run, eq("f", "1")), Code.EXISTS, "has an end");
        var set = sets().getFirst();
        assertThat(sets()).hasSize(1);
        assertThat(set.status()).isEqualTo("COMPLETE");
        assertThat(set.end()).isEqualTo(Instant.parse(T1));
        assertThat(set.created()).isEqualTo(Instant.parse(EARLY));
        assertThat(set.models()).extracting(Runs.Model::profile).containsExactly("EQ", "SSH", "TP");
        assertThat(set.models()).allMatch(Runs.Model::isLate);
        assertThat(set.runs()).containsExactly(run);
        assertThat(set.chosen()).containsExactlyElementsOf(set.models().stream().skip(1).map(Runs.Model::id).toList());
        var details = service.details(archive, run, ALL);
        assertThat(details.run().files()).isEqualTo(Map.of("NEW", 2));
        assertThat(details.run().sets()).isEqualTo(Map.of("COMPLETE", 1));
        assertThat(details.run().process()).isEqualTo("1D");
        assertThat(details.files()).extracting(Runs.File::file).containsExactly("urn:uuid:as", "urn:uuid:at");
    }

    // [utest->dsn~archive-newest~1]
    @Test
    void theNewestImportAppliesForEachHour() throws Exception {
        load(eq("e", "1"));
        load(join(hour("a0", T0, EARLY, "e"), hour("a1", T1, EARLY, "e")));
        load(join(hour("b1", T1, LATER, "e"), hour("b2", T2, LATER, "e")));
        assertThat(states()).containsExactly(T0 + " COMPLETE applies", T1 + " COMPLETE applies", T1 + " COMPLETE", T2 + " COMPLETE applies");
        // This import arrives later, but its files are older.
        load(hour("c2", T2, "2025-12-31T10:00:00Z", "e"));
        assertThat(sets().stream().filter(Sets.Set::isApplied).map(set -> set.models().get(1).identifier())).containsExactly("urn:uuid:a0s", "urn:uuid:b1s", "urn:uuid:b2s");
        // The newest one is not complete.
        load(hour("d0", T0, LATER, "unknown"));
        assertThat(states()).startsWith(T0 + " INCOMPLETE", T0 + " COMPLETE applies older");
        var overview = service.overview(archive, Instant.parse(T0), Instant.parse("2026-01-01T04:00:00Z"), Duration.ofHours(1), null, ALL);
        assertThat(overview.authorities()).singleElement().satisfies(row -> {
            assertThat(row.states()).isEqualTo("OCC-");
            assertThat(row.versions()).containsExactly(2, 2, 2, 0);
        });
        assertThat(service.overview(archive, Instant.parse("2027-01-01T00:00:00Z"), Instant.parse("2027-01-01T02:00:00Z"), Duration.ofHours(1), NORTH, ALL).authorities())
                .singleElement().satisfies(row -> assertThat(row.states()).isEqualTo("--"));
    }

    // [utest->dsn~archive-sets~1]
    @Test
    void aLaterImportCanCompleteASet() throws Exception {
        load(hour("a", T0, EARLY, "e"));
        assertThat(sets().getFirst().missingModels()).containsExactly("urn:uuid:e");
        assertThat(sets().getFirst().missingProfiles()).containsExactly("EQ");
        var run = service.start(archive, "anna", null);
        send(service, run, eq("e", "1"));
        // The file of an import that failed is also in the archive.
        service.fail(archive, run, "stopped");
        assertThat(states()).containsExactly(T0 + " COMPLETE applies");
        assertThat(service.details(archive, run, ALL).run().error()).isEqualTo("stopped");
        // The arrival of the equipment does not make the set newer.
        assertThat(sets().getFirst().created()).isEqualTo(Instant.parse(EARLY));
    }

    // [utest->dsn~archive-sets~1]
    @Test
    void differencesCanStartFromAnEarlierImport() throws Exception {
        load(eq("e", "1"));
        load(hour("a", T0, EARLY, "e"));
        load(Files.difference("d", "as", LATER, Files.more(null, "SSH", T1)), Files.full("bt", NORTH, "TP", T1, LATER, "1", "e", "d"));
        assertThat(states()).containsExactly(T0 + " COMPLETE applies", T1 + " COMPLETE applies");
        assertThat(sets().getLast().models()).extracting(Runs.Model::identifier).contains("urn:uuid:as", "urn:uuid:d");
        // This file does not tell its data, and the archive does not know its base.
        var run = load(Files.difference("x", "unknown", LATER, ""));
        assertThat(service.details(archive, run, ALL).files().getFirst().message()).contains("belongs to no set");
    }

    // [utest->dsn~archive-contents~1]
    // [utest->dsn~archive-sets~1]
    @Test
    void anIdentifierWithOtherContentIsAConflict() throws Exception {
        var first = load(eq("e", "1"));
        load(hour("a", T0, EARLY, "e"));
        var run = service.start(archive, "anna", null);
        assertThat(send(service, run, eq("e", "2"))).extracting(FileResult::result).containsExactly(Result.CONFLICT);
        send(service, run, hour("b", T0, LATER, "e"));
        service.end(archive, run, null);
        // A complete set never changes.
        assertThat(states()).containsExactly(T0 + " CONFLICT", T0 + " COMPLETE applies older");
        assertThat(sets().getFirst().reason()).contains("different content", "urn:uuid:e");
        assertThat(service.details(archive, run, ALL).run().files()).isEqualTo(Map.of("CONFLICT", 1, "NEW", 2));
        assertThat(first).isNotNull();
    }

    // [utest->dsn~archive-deletion~1]
    @Test
    void theDeletionOfTheIncorrectFileSolvesAConflict() throws Exception {
        var incorrect = load(eq("e", "wrong"));
        load(join(new String[]{eq("e", "right")}, hour("a", T0, EARLY, "e")));
        assertThat(states()).containsExactly(T0 + " CONFLICT");
        assertThat(service.delete(archive, incorrect, EVERYTHING)).isEqualTo(new Runs.Deleted(0, 1, 0, 0));
        assertThat(states()).containsExactly(T0 + " COMPLETE applies");
        var equipment = sets().getFirst().models().getFirst();
        assertThat(equipment.status()).isEqualTo("RECEIVED");
        assertThat(read(service, archive, equipment.id())).asString().contains(">right<");
    }

    // [utest->dsn~archive-deletion~1]
    @Test
    void aDeletionKeepsWhatOthersNeed() throws Exception {
        var equipment = load(eq("e", "1"));
        var one = load(hour("a", T0, EARLY, "e"));
        var two = load(hour("b", T0, LATER, "e"));
        assertThat(sets().getFirst().isApplied()).isTrue();
        var deleted = service.delete(archive, two, EVERYTHING);
        assertThat(deleted.sets()).isEqualTo(1);
        assertThat(deleted.models()).isEqualTo(2);
        // The older set applies again.
        assertThat(states()).containsExactly(T0 + " COMPLETE applies");
        // A set needs the equipment.
        assertThat(service.delete(archive, equipment, EVERYTHING).models()).isZero();
        assertThat(states()).containsExactly(T0 + " COMPLETE applies");
        assertError(() -> service.delete(archive), Code.IN_USE, "contains imports");
        // Nobody needs the equipment any more.
        assertThat(service.delete(archive, one, EVERYTHING).models()).isEqualTo(3);
        for (var table : List.of("delivery_run", "delivered_model", "delivered_set", "delivered_content")) {
            assertThat(count(table, archive)).as(table).isZero();
        }
        assertError(() -> service.delete(archive, one, EVERYTHING), Code.NOT_FOUND, "no import");
        service.delete(archive);
        assertError(() -> service.archive(archive.name()), Code.NOT_FOUND, "no delivery archive");
    }

    // [utest->dsn~archive-deletion~1]
    @Test
    void aDeletionKeepsTheBasesOfDifferences() throws Exception {
        var full = load(eq("e0", "1"));
        var first = load(Files.difference("e1", "e0", EARLY, ""));
        var second = load(Files.difference("e2", "e1", EARLY, ""));
        assertThat(service.delete(archive, full, EVERYTHING).models()).isZero();
        assertThat(service.delete(archive, first, EVERYTHING).models()).isZero();
        assertThat(service.delete(archive, second, EVERYTHING).models()).isEqualTo(3);
        assertThat(count("delivered_content", archive)).isZero();
    }

    /** A file with some blocks. Its data has no repetitions, thus only the base makes it small. */
    private static byte[] large(String id, String time, int blocks, int change) {
        var random = new Random(5);
        var text = new StringBuilder();
        while (text.length() < blocks * Contents.BLOCK - Contents.BLOCK / 2) {
            text.append(Long.toHexString(random.nextLong())).append('\n');
        }
        text.insert(text.length() / 2, "x".repeat(change));
        return Files.bytes(Files.full(id, NORTH, "SSH", time, EARLY, text.toString()));
    }

    private FileResult sendLarge(DeliveryArchives target, UUID run, byte[] file) throws IOException {
        return target.upload(archive, run, null, EVERYTHING, files -> files.xml("large.xml", new ByteArrayInputStream(file))).getFirst();
    }

    private static long stored(long model) {
        return database.read(connection -> Sql.query(connection, "SELECT c.stored FROM delivered_content c JOIN delivered_model m ON m.content = c.id WHERE m.id = ?", row -> row.getLong(1), model))
                .getFirst();
    }

    // [utest->dsn~archive-contents~1]
    // [utest->dsn~archive-download~1]
    // [utest->dsn~archive-metrics~1]
    @Test
    void storesASimilarFileAsASmallDifference() throws Exception {
        var run = service.start(archive, "anna", null);
        var first = large("a", T0, 4, 0);
        var second = large("b", T1, 4, 1000);
        var one = sendLarge(service, run, first);
        var two = sendLarge(other, run, second);
        assertThat(stored(one.model())).isGreaterThan(6_000_000);
        assertThat(stored(two.model())).isLessThan(300_000);
        assertThat(read(other, archive, one.model())).isEqualTo(first);
        assertThat(read(service, archive, two.model())).isEqualTo(second);
        // The same identifier: the service compares the blocks first, and stores only a file with a difference.
        assertThat(sendLarge(service, run, second).result()).isEqualTo(Result.KNOWN);
        var changed = second.clone();
        changed[3 * Contents.BLOCK]++;
        var three = sendLarge(service, run, changed);
        assertThat(three.result()).isEqualTo(Result.CONFLICT);
        assertThat(stored(three.model())).isLessThan(300_000);
        assertThat(read(service, archive, three.model())).isEqualTo(changed);
        // The base stays, because the other files need it.
        assertThat(count("delivered_content", archive)).isEqualTo(3);
        assertThat(METERS.get("cimnemom.archive.files").tag("result", "conflict").counter().count()).isPositive();
        assertThat(METERS.get("cimnemom.archive.stored").counter().count()).isLessThan(METERS.get("cimnemom.archive.received").counter().count());
    }

    // [utest->dsn~archive-contents~1]
    @Test
    void manyFilesOfOneRequestUseOneBase() throws Exception {
        var run = service.start(archive, "anna", null);
        var files = IntStream.range(0, 6).mapToObj(i -> large("f" + i, "2026-01-01T0" + i + ":00:00Z", 2, i)).toList();
        var results = service.upload(archive, run, null, EVERYTHING, target -> {
            for (var file : files) {
                target.xml("x", new ByteArrayInputStream(file));
            }
        });
        assertThat(results.stream().filter(result -> stored(result.model()) > 1_000_000)).hasSize(1);
        for (int i = 0; i < files.size(); i++) {
            assertThat(read(service, archive, results.get(i).model())).isEqualTo(files.get(i));
        }
        // An old base is not useful any more. A new one starts.
        var fresh = service(database, "base-age", "0s");
        assertThat(stored(sendLarge(fresh, run, large("n", T2, 2, 9)).model())).isGreaterThan(1_000_000);
        fresh.close();
    }

    // [utest->dsn~archive-contents~1]
    @Test
    void continuesWithoutABaseThatSomebodyDeleted() {
        var contents = new Contents(database);
        try (var work = new Work(TestSettings.with(Map.of()).archive())) {
            var writer = new ContentWriter(contents, work, archive.id(), 1, "x", new Contents.Content(-1, null, Contents.BLOCK, new byte[0], 10), null);
            writer.write(0, Files.bytes("text"));
            writer.finish(1, 4);
            assertThat(writer.stored().join()).isPositive();
            var hash = new byte[]{1};
            database.write(connection -> {
                Contents.complete(connection, writer.id(), hash, 4, 1);
                return null;
            });
            var content = contents.find(writer.id()).orElseThrow();
            assertThat(content.base()).isNull();
            assertThat(contents.read(content, null, 0)).asString().isEqualTo("text");
        }
    }

    // [utest->dsn~archive-upload~1]
    @Test
    void anInterruptedUploadLeavesNoIncompleteFile() throws Exception {
        var run = service.start(archive, "anna", null);
        var file = large("a", T0, 3, 0);
        var lost = new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("lost");
            }
        };
        assertThatThrownBy(() -> service.upload(archive, run, null, EVERYTHING, files -> {
            files.xml("eq.xml", new ByteArrayInputStream(Files.bytes(eq("e", "1"))));
            files.xml("a.xml", new SequenceInputStream(new ByteArrayInputStream(file, 0, 2 * Contents.BLOCK + 9), lost));
        })).isInstanceOf(IOException.class).hasMessage("lost");
        assertThat(count("delivered_content", archive)).isEqualTo(1);
        assertThat(service.details(archive, run, ALL).files()).extracting(Runs.File::file).containsExactly("eq.xml");
        // The client sends the files again.
        assertThat(sendLarge(service, run, file).result()).isEqualTo(Result.NEW);
        assertThat(count("delivered_content", archive)).isEqualTo(2);
    }

    // [utest->dsn~archive-headers~1]
    // [utest->dsn~archive-contents~1]
    @Test
    void keepsAnUnreadableFileAndAcceptsTheCorrectOne() throws Exception {
        var run = service.start(archive, "anna", null);
        var file = Files.full("a", NORTH, "SSH", T0, EARLY, "1");
        var cut = file.substring(0, file.length() - 15);
        var result = send(service, run, cut, "text", "").stream().toList();
        assertThat(result).extracting(FileResult::result).containsOnly(Result.UNREADABLE);
        assertThat(result.getFirst().message()).isEqualTo("The end of the document is missing.");
        assertThat(result.getFirst().profile()).isEqualTo("SSH");
        assertThat(read(service, archive, result.getFirst().model())).asString().isEqualTo(cut);
        assertThat(read(service, archive, result.get(2).model())).isEmpty();
        assertThat(send(service, run, file, cut)).extracting(FileResult::result).containsExactly(Result.NEW, Result.UNREADABLE);
        service.end(archive, run, null);
        assertThat(sets()).singleElement().satisfies(set -> assertThat(set.models()).hasSize(1));
    }

    private static <T> List<T> together(List<Callable<T>> actions) throws Exception {
        try (var threads = Executors.newFixedThreadPool(actions.size())) {
            var results = new ArrayList<T>();
            for (var result : threads.invokeAll(actions, 60, TimeUnit.SECONDS)) {
                results.add(result.get());
            }
            return results;
        }
    }

    // [utest->dsn~archive-runs~1]
    @Test
    void twoServersCanReceiveTheSameImport() throws Exception {
        var files = join(new String[]{eq("e", "1")}, hour("a", T0, EARLY, "e"), hour("b", T1, EARLY, "e"), hour("c", T2, EARLY, "e"));
        for (int round = 0; round < 5; round++) {
            makeArchive();
            List<UUID> runs = together(List.of(() -> load(service, files), () -> load(other, files), () -> load(other, files)));
            assertThat(states()).containsExactly(T0 + " COMPLETE applies", T1 + " COMPLETE applies", T2 + " COMPLETE applies");
            assertThat(sets()).allSatisfy(set -> assertThat(set.runs()).containsExactlyInAnyOrderElementsOf(runs));
            assertThat(count("delivered_model", archive)).isEqualTo(files.length);
            assertThat(count("delivered_content", archive)).isEqualTo(files.length);
        }
    }

    // [utest->dsn~archive-upload~1]
    @Test
    void someRequestsCanSendTheFilesOfOneImport() throws Exception {
        var run = service.start(archive, "anna", null);
        together(List.of(() -> send(service, run, eq("e", "1")), () -> send(service, run, hour("a", T0, EARLY, "e")), () -> send(other, run, hour("b", T1, EARLY, "e"))));
        service.end(archive, run, 5);
        assertThat(states()).containsExactly(T0 + " COMPLETE applies", T1 + " COMPLETE applies");
    }

    // [utest->dsn~archive-runs~1]
    @Test
    void theEndOfAnImportStopsItsUploads() throws Exception {
        var run = service.start(archive, "anna", null);
        var isReading = new CountDownLatch(1);
        var isClosed = new CountDownLatch(1);
        var file = large("a", T0, 2, 0);
        try (var threads = Executors.newSingleThreadExecutor()) {
            var upload = threads.submit(() -> other.upload(archive, run, null, EVERYTHING, files -> files.xml("a.xml", new SequenceInputStream(
                    new ByteArrayInputStream(file, 0, Contents.BLOCK + 5), new ByteArrayInputStream(file, Contents.BLOCK + 5, file.length) {
                        @Override
                        public synchronized int read(byte[] buffer, int offset, int length) {
                            isReading.countDown();
                            try {
                                isClosed.await();
                            } catch (InterruptedException e) {
                                throw new IllegalStateException(e);
                            }
                            return super.read(buffer, offset, length);
                        }
                    }))));
            isReading.await();
            service.end(archive, run, null);
            isClosed.countDown();
            assertThatThrownBy(upload::get).rootCause().isInstanceOf(Exception.class);
        }
        assertThat(count("delivered_content", archive)).isZero();
        assertThat(service.details(archive, run, ALL).files()).isEmpty();
    }

    // [utest->dsn~archive-runs~1]
    @Test
    void closesForgottenImports() throws Exception {
        var forgotten = service.start(archive, "anna", null);
        send(service, forgotten, eq("e", "1"));
        database.write(connection -> Sql.update(connection, "UPDATE delivery_run SET started = started - interval '3 days' WHERE public_id = ?", forgotten));
        // A file came a short time ago.
        service.start(archive, "anna", null);
        assertThat(service.details(archive, forgotten, ALL).run().status()).isEqualTo(Runs.Status.OPEN);
        database.write(connection -> Sql.update(connection, "UPDATE delivery_run_model SET arrived = arrived - interval '3 days' WHERE run = (SELECT id FROM delivery_run WHERE public_id = ?)", forgotten));
        service.start(archive, "anna", null);
        assertThat(service.details(archive, forgotten, ALL).run().status()).isEqualTo(Runs.Status.FAILED);
    }

    // [utest->dsn~archive-lists~1]
    @Test
    void showsTheRunsFromNewToOld() throws Exception {
        var one = load(eq("e", "1"));
        var two = load(hour("a", T0, EARLY, "e"));
        assertThat(service.runs(archive, null, 10, ALL)).extracting(Runs.Run::id).containsExactly(two, one);
        assertThat(service.runs(archive, null, 1, ALL)).extracting(Runs.Run::id).containsExactly(two);
        assertThat(service.runs(archive, service.details(archive, two, ALL).run().started(), 10, ALL)).extracting(Runs.Run::id).containsExactly(one);
        assertError(() -> service.runs(archive, null, 0, ALL), Code.INVALID, "limit");
        assertError(() -> service.details(archive, UUID.randomUUID(), ALL), Code.NOT_FOUND, "no import");
        assertError(() -> service.original(archive, 0, ALL), Code.NOT_FOUND, "no file");
    }

    // [utest->dsn~archive-limits~1]
    @Test
    void hasLimits() throws Exception {
        load(join(new String[]{eq("e", "1")}, hour("a", T0, EARLY, "e"), hour("b", T1, EARLY, "e")));
        var small = service(database, "max-sets", "1", "max-times", "2", "max-files", "1", "max-file-size", "1KB");
        var run = service.start(archive, "anna", null);
        var from = Instant.parse(T0);
        var to = Instant.parse(T2);
        assertError(() -> small.sets(archive, from, to, null, ALL), Code.TOO_LARGE, "more than 1 sets");
        assertThat(small.sets(archive, from, to, "unknown", ALL)).isEmpty();
        assertError(() -> small.sets(archive, to, from, null, ALL), Code.INVALID, "before its end");
        assertError(() -> small.overview(archive, from, to, Duration.ofMinutes(15), null, ALL), Code.TOO_LARGE, "has 8 times");
        assertError(() -> small.overview(archive, from, to, Duration.ZERO, null, ALL), Code.INVALID, "step");
        assertError(() -> send(small, run, "a", "b"), Code.TOO_LARGE, "more than 1 files");
        assertError(() -> send(small, run, eq("f", "1".repeat(1024))), Code.TOO_LARGE, "larger than the limit");
        small.close();
        assertError(() -> service.put("a/b", List.of("EQ"), Duration.ofHours(1)), Code.INVALID, "not permitted");
        assertError(() -> service.put("a", List.of(), Duration.ofHours(1)), Code.INVALID, "short names");
        assertError(() -> service.put("a", List.of("EQ"), Duration.ZERO), Code.INVALID, "longest period");
        var none = new DeliveryArchives(null, TestSettings.with(Map.of()).archive(), METERS);
        assertError(none::archives, Code.BUSY, "need a PostgreSQL database");
        none.close();
    }
}
