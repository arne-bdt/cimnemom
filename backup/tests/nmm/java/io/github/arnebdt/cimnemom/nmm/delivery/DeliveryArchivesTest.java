package io.github.arnebdt.cimnemom.nmm.delivery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.postgresql.PostgreSQLContainer;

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
        public boolean canRead(String authority, List<String> profiles) {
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
                "SteadyStateHypothesis", "nmm.archive.profiles.TP", "Topology", "nmm.archive.profiles.EQBD", "EquipmentBoundary", "nmm.archive.profiles-without-own-set", "EQ,EQBD",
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
        return target.upload(archive, run, null, ALL, EVERYTHING, receiver -> {
            for (var file : files) {
                receiver.xml(null, new ByteArrayInputStream(Files.bytes(file)));
            }
        });
    }

    private UUID load(DeliveryArchives target, String... files) throws IOException {
        var run = target.start(archive, "anna", null);
        send(target, run, files);
        target.end(archive, run, files.length, ALL, EVERYTHING);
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
        target.write(ALL, target.original(archive, model, ALL), () -> out);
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
        assertError(() -> service.end(archive, run, 3, ALL, EVERYTHING), Code.INVALID, "has 2 files, and not 3");
        service.end(archive, run, 2, ALL, EVERYTHING);
        // The client did not get the first answer.
        service.end(archive, run, 2, ALL, EVERYTHING);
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
                .singleElement().satisfies(row -> assertThat(row.states() + row.marks()).isEqualTo("--.."));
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
        service.end(archive, run, null, ALL, EVERYTHING);
        // A complete set never changes.
        assertThat(states()).containsExactly(T0 + " CONFLICT", T0 + " COMPLETE applies older");
        assertThat(sets().getFirst().reason()).contains("different content", "urn:uuid:e");
        assertThat(service.details(archive, run, ALL).run().files()).isEqualTo(Map.of("CONFLICT", 1, "NEW", 2));
        assertThat(first).isNotNull();
    }

    private String overview(String to) {
        var row = service.overview(archive, Instant.parse(T0), Instant.parse(to), Duration.ofHours(1), null, ALL).authorities().getFirst();
        return row.states() + " " + row.marks();
    }

    private static String cut(String file) {
        return file.substring(0, file.length() - 15);
    }

    // [utest->dsn~archive-sets~1]
    // [utest->dsn~archive-overview~1]
    @Test
    void marksATimeWithoutItsOwnFile() throws Exception {
        load(eq("e", "1"));
        var late = hour("b", T1, EARLY, "e");
        // These headers do not tell which files belong together.
        var run = load(Files.full("as", NORTH, "SSH", T0, EARLY, "a", "e"), Files.full("at", NORTH, "TP", T0, EARLY, "a", "e"), late[0]);
        assertThat(overview(T2)).isEqualTo("CC .T");
        assertThat(sets().getFirst().otherTimes()).isEmpty();
        assertThat(sets().getLast().otherTimes()).containsExactly(new Sets.OtherTime("TP", Instant.parse(T0)));
        assertThat(service.details(archive, run, ALL).otherTimes()).containsExactly(new Runs.OtherTimes(NORTH, "TP", Instant.parse(T0), 1, Instant.parse(T1), Instant.parse(T1)));
        assertThat(service.details(archive, run, only("SSH")).otherTimes()).isEmpty();
        assertThat(service.sets(archive, Instant.parse(T1), Instant.parse(T2), null, only("SSH")).getFirst().otherTimes()).isEmpty();
        // The archive received this TP, but nobody can read it. Thus the older set applies.
        load(join(hour("c", T0, LATER, "e"), new String[]{hour("d", T1, LATER, "e")[0], cut(hour("d", T1, LATER, "e")[1])}));
        assertThat(overview(T2)).isEqualTo("CO .T");
        // One second later. Only the time of the unreadable file is new.
        load(join(hour("c", T0, LATER, "e"), new String[]{late[0], cut(hour("f", T1, "2025-12-31T20:00:00Z", "e")[1])}));
        assertThat(overview(T2)).isEqualTo("CO .T");
        assertThat(sets().get(2).created()).isEqualTo(Instant.parse("2025-12-31T20:00:00Z"));
        assertThat(sets().get(2).reason()).contains("nobody can use (TP)");
        assertThat(sets().get(2).models()).extracting(Runs.Model::status).contains("UNREADABLE");
    }

    // [utest->dsn~archive-sets~1]
    // [utest->dsn~archive-marks~1]
    @Test
    void aTopologyBelongsToItsHypothesis() throws Exception {
        load(eq("e", "1"));
        // Without the TP for the second hour, the one of the first hour does not apply: it names an SSH.
        load(join(hour("a", T0, EARLY, "e"), new String[]{hour("b", T1, EARLY, "e")[0]}));
        assertThat(overview(T2)).isEqualTo("CI ..");
        assertThat(sets().getLast().reason()).isEqualTo("The TP urn:uuid:at names the SSH urn:uuid:as for 2026-01-01T00:00:00Z. It does not belong to the SSH urn:uuid:bs for 2026-01-01T01:00:00Z.");
        assertThat(service.sets(archive, Instant.parse(T1), Instant.parse(T2), null, only("SSH")).getFirst().reason()).isNull();
        // A corrected SSH arrives with the old TP. The set stays usable, also if the old SSH arrives later.
        makeArchive();
        load(eq("e", "1"));
        var old = hour("a", T0, EARLY, "e");
        var corrected = Files.full("n", NORTH, "SSH", T0, LATER, "2", "e").replace("</md:FullModel>", "<md:Model.Supersedes rdf:resource=\"urn:uuid:as\"/></md:FullModel>");
        load(corrected, old[1]);
        assertThat(sets().getFirst().missingModels()).containsExactly("urn:uuid:as");
        load(old[0]);
        assertThat(overview(T1)).isEqualTo("C S");
        var set = sets().stream().filter(Sets.Set::isApplied).findFirst().orElseThrow();
        assertThat(set.oldVersions()).containsExactly("urn:uuid:as");
        assertThat(set.chosen()).hasSize(2);
        assertThat(service.sets(archive, Instant.parse(T0), Instant.parse(T1), null, only("SSH"))).allSatisfy(one -> assertThat(one.oldVersions()).isEmpty());
        // The new TP names the new SSH.
        load(corrected, Files.full("nt", NORTH, "TP", T0, LATER, "2", "n"));
        assertThat(overview(T1)).isEqualTo("C .");
    }

    private static Reading only(String profile) {
        return new Reading() {
            @Override
            public boolean canRead(String authority, List<String> profiles) {
                return profiles.equals(List.of(profile));
            }

            @Override
            public String user() {
                return "anna";
            }
        };
    }

    private Sets.Overview overview(DeliveryArchives target, String from, String to, Reading reading) {
        return target.overview(archive, Instant.parse(from), Instant.parse(to), Duration.ofMinutes(15), null, reading);
    }

    // [utest->dsn~archive-overview~1]
    // [utest->dsn~archive-lists~1]
    // [utest->dsn~archive-marks~1]
    @Test
    void oneImportForEachQuarterShowsAnAbsentOne() throws Exception {
        load(eq("e", "1"));
        for (var minute : List.of("00", "15", "45")) {
            load(hour("q" + minute, "2026-01-01T00:" + minute + ":00Z", EARLY, "e"));
        }
        var row = overview(service, T0, T1, ALL).authorities().getFirst();
        assertThat(row.states() + row.marks()).isEqualTo("CCCC..L.");
        // The same answer, although the request does not contain the other quarters.
        var set = service.sets(archive, Instant.parse("2026-01-01T00:30:00Z"), Instant.parse("2026-01-01T00:45:00Z"), null, ALL).stream().filter(Sets.Set::isApplied).findFirst().orElseThrow();
        assertThat(set.assumedFrom()).isEqualTo(Instant.parse("2026-01-01T00:30:00Z"));
        assertThat(overview(service, "2026-01-01T00:30:00Z", "2026-01-01T00:45:00Z", ALL).authorities().getFirst().marks()).isEqualTo("L");
        // One import for each hour is the usual case.
        makeArchive();
        load(eq("e", "1"));
        load(hour("a", T0, EARLY, "e"));
        load(hour("b", T2, EARLY, "e"));
        assertThat(overview("2026-01-01T03:00:00Z")).isEqualTo("C-C ...");
        assertThat(sets()).allMatch(one -> one.assumedFrom() == null && one.newerImports().count() == 0 && one.otherContents().isEmpty());
    }

    // [utest->dsn~archive-sets~1]
    @Test
    void oneCompleteImportMakesTheLengthCertain() throws Exception {
        load(eq("e", "1"));
        var files = join(hour("a", T0, EARLY, "e"), hour("b", "2026-01-01T00:30:00Z", EARLY, "e"));
        DeliveredFiles.Source damaged = receiver -> {
            for (var file : files) {
                receiver.xml(null, new ByteArrayInputStream(Files.bytes(file)));
            }
            receiver.damaged("b.zip", "damaged");
        };
        var first = service.start(archive, "anna", null);
        service.upload(archive, first, null, ALL, EVERYTHING, damaged);
        service.end(archive, first, null, ALL, EVERYTHING);
        assertThat(overview(T1)).isEqualTo("C L");
        assertThat(sets().getFirst().assumedFrom()).isEqualTo(Instant.parse(T0));
        var complete = load(files);
        assertThat(sets()).hasSize(2);
        assertThat(overview(T1)).isEqualTo("C .");
        service.delete(archive, complete, EVERYTHING);
        assertThat(overview(T1)).isEqualTo("C L");
    }

    // [utest->dsn~archive-lists~1]
    // [utest->dsn~archive-overview~1]
    // [utest->dsn~archive-newer-imports~1]
    @Test
    void namesNewerImportsWithFilesOfAnUnknownTime() throws Exception {
        load(eq("e", "1"));
        // Without a set, this message is also necessary.
        var before = service.start(archive, "anna", null);
        service.upload(archive, before, null, ALL, EVERYTHING, files -> files.damaged("x.zip", "damaged"));
        service.end(archive, before, null, ALL, EVERYTHING);
        assertThat(overview(service, T0, T1, ALL).newerImports().imports()).extracting(Sets.Import::id).containsExactly(before);
        load(hour("a", T0, EARLY, "e"));
        assertThat(overview(service, T0, T1, ALL).newerImports().count()).isZero();
        var damaged = service.start(archive, "anna", "1D");
        service.upload(archive, damaged, null, ALL, EVERYTHING, files -> files.damaged("x.zip", "damaged"));
        service.end(archive, damaged, null, ALL, EVERYTHING);
        var without = load(Files.full("w", null, "SSH", T0, LATER, "1", "e"));
        var difference = load(Files.difference("d", "b", LATER, Files.more(null, "SSH", T0)));
        // This file has an authority, but no time. It tells nothing about others.
        var south = load(Files.full("u", "south", "SSH", null, LATER, "1", "e"));
        var newer = overview(service, T0, T1, ALL).newerImports();
        assertThat(newer.count()).isEqualTo(4);
        assertThat(newer.imports()).extracting(Sets.Import::id).containsExactly(south, difference, without, damaged);
        assertThat(sets().getFirst().newerImports().imports()).extracting(Sets.Import::id).containsExactly(difference, without, damaged);
        assertThat(service.overview(archive, Instant.parse(T0), Instant.parse(T1), Duration.ofHours(1), NORTH, ALL).newerImports().count()).isEqualTo(3);
        // A user who cannot see the files does not see the imports.
        assertThat(overview(service, T0, T1, only("SSH")).newerImports()).isEqualTo(new Sets.NewerImports(4, newer.imports()));
        assertThat(overview(service, T0, T1, only("TP")).newerImports().count()).isEqualTo(4);
        assertThat(overview(service, T0, T1, stranger("SSH")).newerImports().imports()).extracting(Sets.Import::id).containsExactly(south);
        var few = service(database, "max-newer-imports", "1");
        assertThat(overview(few, T0, T1, ALL).newerImports()).isEqualTo(new Sets.NewerImports(4, newer.imports().subList(0, 1)));
        few.close();
        // Now the data of the difference is known.
        load(Files.full("b", NORTH, "SSH", "2025-12-30T00:00:00Z", EARLY, "1", "e"));
        assertThat(sets().stream().filter(Sets.Set::isApplied).findFirst().orElseThrow().newerImports().imports()).extracting(Sets.Import::id).containsExactly(without, damaged);
        // An import with older files that arrives later does not hide the damaged one, because it has no newer creation time.
        makeArchive();
        load(eq("e", "1"));
        var mixed = service.start(archive, "anna", null);
        service.upload(archive, mixed, null, ALL, EVERYTHING, files -> {
            files.damaged("x.zip", "damaged");
            files.xml(null, new ByteArrayInputStream(Files.bytes(Files.full("z", NORTH, "SSH", T2, LATER, "1", "e"))));
        });
        service.end(archive, mixed, null, ALL, EVERYTHING);
        load(hour("a", T0, EARLY, "e"));
        assertThat(sets().getFirst().newerImports().count()).isEqualTo(1);
    }

    /** A user with one profile, who did not send any file. */
    private static Reading stranger(String profile) {
        return new Reading() {
            @Override
            public boolean canRead(String authority, List<String> profiles) {
                return authority != null && profiles.equals(List.of(profile));
            }

            @Override
            public String user() {
                return "max";
            }
        };
    }

    // [utest->dsn~archive-sets~1]
    // [utest->dsn~archive-newer-imports~1]
    @Test
    void anErrorForOneAuthorityIsVisible() throws Exception {
        load(eq("e", "1"));
        load(hour("a", T0, EARLY, "e"));
        database.write(connection -> Sql.update(connection, "ALTER TABLE delivered_set ADD CONSTRAINT for_this_test CHECK (authority <> 'south' OR archive <> " + archive.id() + ")"));
        try {
            var run = load(Files.full("x", "south", "SSH", T0, LATER, "1", "e"));
            assertThat(overview(service, T0, T1, ALL).newerImports().imports()).extracting(Sets.Import::id).containsExactly(run);
        } finally {
            database.write(connection -> Sql.update(connection, "ALTER TABLE delivered_set DROP CONSTRAINT for_this_test"));
        }
    }

    // [utest->dsn~archive-sets~1]
    // [utest->dsn~archive-overview~1]
    // [utest->dsn~archive-marks~1]
    @Test
    void marksASetWithAFileThatExistsWithOtherContent() throws Exception {
        load(eq("e", "1"));
        load(join(hour("a", T0, EARLY, "e"), hour("b", T1, EARLY, "f")));
        load(eq("f", "1"));
        assertThat(overview(T2)).isEqualTo("CC ..");
        // The same SSH and TP, but a corrected EQ with the same identifier.
        var corrected = load(join(new String[]{eq("e", "2")}, hour("a", T0, EARLY, "e")));
        assertThat(overview(T2)).isEqualTo("CC V.");
        assertThat(sets().getFirst().otherContents()).containsExactly("urn:uuid:e");
        assertThat(sets().getLast().otherContents()).isEmpty();
        assertThat(service.sets(archive, Instant.parse(T0), Instant.parse(T1), null, only("SSH")).getFirst().otherContents()).isEmpty();
        service.delete(archive, corrected, EVERYTHING);
        assertThat(overview(T2)).isEqualTo("CC ..");
    }

    // [utest->dsn~archive-lists~1]
    // [utest->dsn~archive-permissions~1]
    @Test
    void theListOfImportsHasTheLimitAfterThePermissions() throws Exception {
        var visible = new ArrayList<UUID>();
        for (int i = 0; i < 3; i++) {
            visible.addFirst(load(Files.full("s" + i, NORTH, "SSH", T0, EARLY, "1")));
            for (int j = 0; j < 4; j++) {
                load(Files.full("t" + i + j, NORTH, "TP", T0, EARLY, "1"));
            }
        }
        assertThat(service.runs(archive, null, 2, stranger("SSH"))).extracting(Runs.Run::id).containsExactlyElementsOf(visible.subList(0, 2));
        var last = service.runs(archive, null, 2, stranger("SSH")).getLast().started();
        assertThat(service.runs(archive, last, 2, stranger("SSH"))).extracting(Runs.Run::id).containsExactly(visible.getLast());
        assertThat(service.runs(archive, null, 5, stranger("SSH"))).hasSize(3);
        assertThat(service.runs(archive, null, 2, stranger("DL"))).isEmpty();
        assertThat(service.runs(archive, null, 6, ALL)).hasSize(6);
    }

    // [utest->dsn~archive-runs~1]
    @Test
    void anUploadDoesNotReadTheOtherFilesOfTheImport() throws Exception {
        var run = service.start(archive, "anna", null);
        send(service, run, hour("a", T0, EARLY, "e"));
        var counted = new AtomicInteger();
        var author = new Reading() {
            @Override
            public boolean canRead(String authority, List<String> profiles) {
                counted.incrementAndGet();
                return false;
            }

            @Override
            public String user() {
                return "anna";
            }
        };
        service.upload(archive, run, null, author, EVERYTHING, files -> files.ignored("a"));
        assertThat(counted).hasValue(0);
    }

    // [utest->dsn~archive-sets~1]
    @Test
    void aDamagedArchiveStopsAssumptions() throws Exception {
        load(eq("e", "1"));
        var run = service.start(archive, "anna", null);
        service.upload(archive, run, null, ALL, EVERYTHING, files -> {
            for (var file : join(hour("a", T0, EARLY, "e"), new String[]{hour("b", T1, EARLY, "e")[0]})) {
                files.xml(null, new ByteArrayInputStream(Files.bytes(file)));
            }
            files.damaged("b.zip", "damaged");
        });
        service.end(archive, run, 3, ALL, EVERYTHING);
        assertThat(overview(T2)).isEqualTo("CI L.");
        assertThat(sets().getLast().missingProfiles()).containsExactly("TP");
    }

    // [utest->dsn~archive-sets~1]
    // [utest->dsn~archive-headers~1]
    @Test
    void oneFileStopsTheSetsOfNoOtherAuthority() throws Exception {
        load(eq("e", "1"));
        var random = new Random(3);
        // An index cannot compress this text.
        var name = random.ints(3000, 'a', 'z' + 1).mapToObj(Character::toString).collect(Collectors.joining());
        var other = Files.full(name, "http://example.org/south", "SSH", T0, EARLY, "1", name);
        var many = IntStream.range(0, 500).mapToObj(i -> Files.full("m" + i, "http://example.org/south", "SSH", T0, EARLY, "1", "e")
                .replace(Files.PROFILES.get("SSH"), "http://example.org/P" + i)).toArray(String[]::new);
        var run = load(join(new String[]{Files.full("n", name, "SSH", T0, EARLY, "1", "e"), other, Files.difference("d", name, EARLY, "")}, many, hour("a", T0, EARLY, "e")));
        assertThat(states()).containsExactly(T0 + " COMPLETE applies", T0 + " INCOMPLETE");
        assertThat(service.details(archive, run, ALL).run().files()).isEqualTo(Map.of("UNREADABLE", 3, "NEW", 502));
        // Also an error that nobody expects.
        makeArchive();
        load(eq("e", "1"));
        database.write(connection -> Sql.update(connection, "ALTER TABLE delivered_set ADD CONSTRAINT for_a_test CHECK (authority <> 'south' OR archive <> " + archive.id() + ")"));
        try {
            run = load(join(hour("a", T0, EARLY, "e"), new String[]{Files.full("x", "south", "SSH", T0, EARLY, "1", "e")}));
            assertThat(states()).containsExactly(T0 + " COMPLETE applies");
            assertThat(service.details(archive, run, ALL).run().error()).contains("internal error", "south").doesNotContain(NORTH);
        } finally {
            database.write(connection -> Sql.update(connection, "ALTER TABLE delivered_set DROP CONSTRAINT for_a_test"));
        }
    }

    // [utest->dsn~archive-sets~1]
    @Test
    void aBaseCanTellTheDataOfAnEarlierImport() throws Exception {
        load(eq("e", "1"));
        // The second difference needs the first one, and this one needs a base that is not there.
        load(Files.difference("d1", "b", LATER, ""));
        var run = load(Files.difference("d2", "d1", LATER, Files.more(null, "SSH", T1)), Files.full("t", NORTH, "TP", T1, LATER, "1", "e"));
        assertThat(states()).containsExactly(T1 + " INCOMPLETE");
        assertThat(service.details(archive, run, ALL).files().getFirst().message()).contains("belongs to no set");
        load(Files.full("b", NORTH, "SSH", "2025-12-30T00:00:00Z", EARLY, "1", "e"));
        assertThat(states()).containsExactly(T1 + " COMPLETE applies");
        assertThat(service.details(archive, run, ALL).files()).allMatch(file -> file.message() == null);
        assertThat(service.details(archive, run, ALL).run().sets()).isEqualTo(Map.of("COMPLETE", 1));
        // The same base again changes nothing.
        var set = sets().getFirst().id();
        load(Files.full("b", NORTH, "SSH", "2025-12-30T00:00:00Z", EARLY, "1", "e"));
        assertThat(sets().getFirst().id()).isEqualTo(set);
    }

    // [utest->dsn~archive-headers~1]
    // [utest->dsn~archive-permissions~1]
    @Test
    void examinesThePermissionAfterTheCompleteHeader() throws Exception {
        var run = service.start(archive, "anna", null);
        // The writer of this file has its authority and its profile after the differences.
        var file = Files.difference("d", "b", LATER, Files.more(NORTH, "SSH", T1));
        assertThat(send(service, run, file).getFirst().authority()).isEqualTo(NORTH);
        assertThat(service.details(archive, run, ALL).files().getFirst().model().profiles()).containsExactly("SSH");
        assertThatThrownBy(() -> service.upload(archive, run, "south", ALL, (authority, profiles) -> {
            if (NORTH.equals(authority)) {
                throw new IllegalStateException("denied " + profiles);
            }
        }, files -> files.xml(null, new ByteArrayInputStream(Files.bytes(file.replace(">5<", ">6<")))))).hasMessage("denied [SSH]");
        assertThat(count("delivered_content", archive)).isEqualTo(1);
    }

    // [utest->dsn~archive-headers~1]
    @Test
    void tellsWhyAFileWithSeveralProfilesHasNoSet() throws Exception {
        var profile = "<md:Model.profile>" + Files.PROFILES.get("SSH") + "</md:Model.profile>";
        var run = load(Files.full("a", NORTH, "SSH", T0, EARLY, "1").replace(profile, profile + profile.replace(Files.PROFILES.get("SSH"), Files.PROFILES.get("EQ"))));
        var file = service.details(archive, run, ALL).files().getFirst();
        assertThat(file.message()).contains("only some of its profiles can start a set");
        assertThat(file.model().profiles()).containsExactly("EQ", "SSH");
        assertError(() -> service.original(archive, file.model().id(), only("EQ")), Code.NOT_FOUND, "no file");
    }

    // [utest->dsn~archive-contents~1]
    @Test
    void aSecondUploadCanTellTheAuthority() throws Exception {
        var run = service.start(archive, "anna", null);
        var file = Files.bytes(Files.full("a", null, "SSH", T0, EARLY, "1"));
        DeliveredFiles.Source source = files -> files.xml("a.xml", new ByteArrayInputStream(file));
        assertThat(service.upload(archive, run, null, ALL, EVERYTHING, source).getFirst().authority()).isNull();
        assertThat(service.upload(archive, run, NORTH, ALL, EVERYTHING, source).getFirst().authority()).isEqualTo(NORTH);
        assertThat(service.details(archive, run, ALL).files().getFirst().model().authority()).isEqualTo(NORTH);
        // The answer is the same as the value in the archive.
        var third = service.upload(archive, run, "south", ALL, EVERYTHING, source).getFirst();
        assertThat(third.authority()).isEqualTo(NORTH);
        assertThat(third.message()).contains("earlier upload");
        assertThatThrownBy(() -> service.upload(archive, run, "south", ALL, (authority, profiles) -> {
            if (authority == null) {
                throw new IllegalStateException("denied");
            }
        }, source)).hasMessage("denied");
    }

    // [utest->dsn~archive-runs~1]
    @Test
    void theNumberOfFilesPermitsRepetitions() throws Exception {
        var run = service.start(archive, "anna", null);
        var boundary = Files.full("bd", NORTH, "EQBD", T0, EARLY, "1");
        var files = hour("a", T0, EARLY, "e");
        // Two authorities have the same boundary. The TP arrived without its end first.
        send(service, run, boundary, files[0], boundary, cut(files[1]), files[1]);
        for (int number : List.of(2, 6)) {
            assertError(() -> service.end(archive, run, number, ALL, EVERYTHING), Code.INVALID, "from 3 to 5 files, and not " + number);
        }
        service.end(archive, run, 4, ALL, EVERYTHING);
        assertThat(sets()).hasSize(1);
        var truncated = service.start(archive, "anna", null);
        send(service, truncated, cut(files[1]), files[1]);
        service.end(archive, truncated, 1, ALL, EVERYTHING);
    }

    // [utest->dsn~archive-deletion~1]
    @Test
    void aDifferenceDoesNotKeepTheIncorrectFile() throws Exception {
        load(eq("e", "1"));
        load(Files.full("b", NORTH, "SSH", T0, EARLY, "right", "e"));
        var incorrect = load(Files.full("b", NORTH, "SSH", T0, EARLY, "wrong", "e"));
        load(Files.difference("d", "b", LATER, Files.more(null, "SSH", T1)), Files.full("t", NORTH, "TP", T1, LATER, "1", "e"));
        assertThat(overview(T2)).endsWith("X ..");
        assertThat(service.delete(archive, incorrect, EVERYTHING).models()).isEqualTo(1);
        assertThat(overview(T2)).endsWith("C ..");
        assertThat(sets().getLast().models()).allMatch(model -> model.status().equals("RECEIVED"));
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
        return target.upload(archive, run, null, ALL, EVERYTHING, files -> files.xml("large.xml", new ByteArrayInputStream(file))).getFirst();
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
        var results = service.upload(archive, run, null, ALL, EVERYTHING, target -> {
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
        assertThatThrownBy(() -> service.upload(archive, run, null, ALL, EVERYTHING, files -> {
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
        service.end(archive, run, null, ALL, EVERYTHING);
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
        service.end(archive, run, 5, ALL, EVERYTHING);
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
            var upload = threads.submit(() -> other.upload(archive, run, null, ALL, EVERYTHING, files -> files.xml("a.xml", new SequenceInputStream(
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
            service.end(archive, run, null, ALL, EVERYTHING);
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
        var few = service(database, "max-profiles", "1", "longest-set", "2h", "max-uploads", "1", "parallel-uploads", "2", "upload-wait", "50ms");
        assertError(() -> few.put("x", List.of("EQ", "TP"), Duration.ofHours(1)), Code.INVALID, "The limit is 1");
        assertError(() -> few.put("x", List.of("EQ"), Duration.ofHours(3)), Code.INVALID, "PT2H");
        // One user has only one place, but another user still has one.
        few.upload(archive, run, null, ALL, EVERYTHING, files -> {
            assertError(() -> send(few, run, "a"), Code.BUSY, "too many uploads of this user");
            few.upload(archive, run, null, only("x"), EVERYTHING, more -> more.ignored("b"));
        });
        few.close();
        assertError(() -> service.put("a/b", List.of("EQ"), Duration.ofHours(1)), Code.INVALID, "not permitted");
        assertError(() -> service.put("a", List.of(), Duration.ofHours(1)), Code.INVALID, "short names");
        assertError(() -> service.put("a", List.of("EQ"), Duration.ZERO), Code.INVALID, "longest period");
        var none = new DeliveryArchives(null, TestSettings.with(Map.of()).archive(), METERS);
        assertError(none::archives, Code.BUSY, "need a PostgreSQL database");
        none.close();
    }
}
