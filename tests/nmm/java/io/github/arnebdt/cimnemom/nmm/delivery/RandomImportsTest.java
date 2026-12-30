package io.github.arnebdt.cimnemom.nmm.delivery;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.arnebdt.cimnemom.data.Database;
import io.github.arnebdt.cimnemom.nmm.config.TestSettings;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeSet;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Nobody notices an incorrect choice of a set. Thus this test compares the archive with a second, very simple calculation, for random imports. They
 * overlap, and they have missing, truncated and damaged files. Each situation arrives in some sequences, and on two servers at the same time.
 */
class RandomImportsTest {

    private static final int SITUATIONS = 12;
    private static final int HOURS = 6;
    private static final Instant DAY = Instant.parse("2026-01-01T00:00:00Z");
    private static final List<String> AUTHORITIES = List.of("http://example.org/north", "http://example.org/south");
    private static final List<String> PROFILES = List.of("SSH", "TP");
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");
    private static final Writing EVERYTHING = (authority, profiles) -> { };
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

    private static final List<Database> DATABASES = new ArrayList<>();
    private static final List<DeliveryArchives> SERVERS = new ArrayList<>();

    @BeforeAll
    static void start() {
        POSTGRES.start();
        var settings = Map.of("nmm.archive.threads", "3", "nmm.archive.memory", "40MB", "nmm.archive.profiles.EQ", "EquipmentCore", "nmm.archive.profiles.SSH", "SteadyStateHypothesis",
                "nmm.archive.profiles.TP", "Topology", "nmm.archive.structural-profiles", "EQ");
        for (int i = 0; i < 2; i++) {
            var database = Database.open(Database.Settings.of(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword(), 6), "nmm").orElseThrow();
            DATABASES.add(database);
            SERVERS.add(new DeliveryArchives(database, TestSettings.with(settings).archive(), new SimpleMeterRegistry()));
        }
    }

    @AfterAll
    static void stop() {
        SERVERS.forEach(DeliveryArchives::close);
        DATABASES.forEach(Database::close);
        POSTGRES.stop();
    }

    private enum Kind {
        FULL,
        /** The header names only the time. All other data comes from a base that can arrive later. */
        DIFFERENCE,
        /** The end of the file is missing. */
        CUT
    }

    private record Place(String authority, String profile, int hour) {
    }

    /** @param number the creation time. A larger number is newer. */
    private record Load(int number, Map<Place, Kind> files, boolean isDamaged) {

        /** The hours for which the import has a file. */
        private TreeSet<Integer> hours(String authority, String profile) {
            return files.keySet().stream().filter(place -> place.authority.equals(authority) && place.profile.equals(profile)).map(Place::hour).collect(Collectors.toCollection(TreeSet::new));
        }

        private static String identifier(int number, Place place) {
            return number + place.authority.substring(place.authority.lastIndexOf('/') + 1) + place.profile + place.hour;
        }

        private List<String> documents() {
            var result = new ArrayList<String>();
            files.forEach((place, kind) -> {
                var time = DAY.plus(Duration.ofHours(place.hour)).toString();
                var created = DAY.minusSeconds(100_000L - number).toString();
                var id = identifier(number, place);
                var equipment = "eq" + place.authority.substring(place.authority.length() - 5);
                var full = Files.full(id, place.authority, place.profile, time, created, String.valueOf(number), equipment);
                result.add(kind == Kind.DIFFERENCE ? Files.difference(id, "base" + place.authority + place.profile, created, "<md:Model.scenarioTime>" + time + "</md:Model.scenarioTime>")
                        : kind == Kind.CUT ? full.substring(0, full.length() - 12) : full);
            });
            return result;
        }
    }

    /** The equipment, and the bases of all differences. They are for a different day. */
    private static List<String> bases() {
        var result = new ArrayList<String>();
        for (var authority : AUTHORITIES) {
            var equipment = "eq" + authority.substring(authority.length() - 5);
            result.add(Files.full(equipment, authority, "EQ", "2025-01-01T00:00:00Z", "2025-01-01T00:00:00Z", "1"));
            for (var profile : PROFILES) {
                result.add(Files.full("base" + authority + profile, authority, profile, "2025-06-01T00:00:00Z", "2025-01-01T00:00:00Z", "1", equipment));
            }
        }
        return result;
    }

    private static List<Load> situation(Random random) {
        var result = new ArrayList<Load>();
        int imports = 2 + random.nextInt(3);
        for (int number = 0; number < imports; number++) {
            var files = new LinkedHashMap<Place, Kind>();
            int first = random.nextInt(3);
            int errors = random.nextInt(3) * 8;
            for (var authority : AUTHORITIES) {
                for (var profile : PROFILES) {
                    // Each profile can have its own distance between two times.
                    int step = random.nextInt(4) == 0 ? 2 : 1;
                    for (int hour = first; hour < HOURS; hour += step) {
                        int chance = random.nextInt(100);
                        if (chance >= errors) {
                            files.put(new Place(authority, profile, hour), chance > 85 ? Kind.DIFFERENCE : Kind.FULL);
                        } else if (chance >= errors / 2) {
                            files.put(new Place(authority, profile, hour), Kind.CUT);
                        }
                    }
                }
            }
            result.add(new Load(number, files, random.nextInt(5) == 0));
        }
        return result;
    }

    // The second calculation. It looks at one hour, and knows nothing about sets.

    /** The hour of the file that a profile uses at one hour, or null. */
    private static Integer source(Load load, String authority, String profile, int hour) {
        var hours = load.hours(authority, profile);
        if (hours.contains(hour)) {
            return hour;
        }
        var before = hours.floor(hour);
        if (before == null) {
            return null;
        }
        int step = 1000;
        for (int one : hours) {
            for (int other : hours) {
                step = one < other ? Math.min(step, other - one) : step;
            }
        }
        boolean isCut = load.files.get(new Place(authority, profile, before)) == Kind.CUT;
        // A file that nobody could get can be the one for this hour.
        return hour - before >= step || load.isDamaged && !isCut ? null : before;
    }

    /** The answer for one hour of one authority: the state, the mark, and the files that apply. */
    private static String expected(List<Load> loads, String authority, int hour) {
        Load newest = null;
        Load usable = null;
        for (var load : loads) {
            boolean isPresent = PROFILES.stream().anyMatch(profile -> load.hours(authority, profile).contains(hour));
            boolean isUsable = PROFILES.stream().allMatch(profile -> {
                var source = source(load, authority, profile, hour);
                return source != null && load.files.get(new Place(authority, profile, source)) != Kind.CUT;
            });
            // The numbers become larger, thus the last one is the newest.
            newest = isPresent ? load : newest;
            usable = isPresent && isUsable ? load : usable;
        }
        if (usable == null) {
            return newest == null ? "- ." : "I .";
        }
        var applied = usable;
        var files = PROFILES.stream().map(profile -> new Place(authority, profile, source(applied, authority, profile, hour))).toList();
        return (usable == newest ? "C" : "O") + (files.stream().allMatch(place -> place.hour == hour) ? " . " : " T ")
                + files.stream().map(place -> "urn:uuid:" + Load.identifier(applied.number, place)).sorted().toList();
    }

    private static void send(DeliveryArchives server, DeliveryArchive archive, List<String> documents, boolean isDamaged) {
        try {
            var run = server.start(archive, "anna", null);
            server.upload(archive, run, null, ALL, EVERYTHING, files -> {
                for (var document : documents) {
                    files.xml(null, new ByteArrayInputStream(Files.bytes(document)));
                }
                if (isDamaged) {
                    files.damaged("part.zip", "damaged");
                }
            });
            server.end(archive, run, documents.size(), ALL, EVERYTHING);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static List<String> answers(DeliveryArchive archive) {
        var server = SERVERS.getFirst();
        var to = DAY.plus(Duration.ofHours(HOURS));
        var rows = server.overview(archive, DAY, to, Duration.ofHours(1), null, ALL).authorities().stream().collect(Collectors.toMap(Sets.Row::authority, row -> row));
        var sets = server.sets(archive, DAY, to, null, ALL).stream().collect(Collectors.toMap(Sets.Set::id, set -> set));
        var result = new ArrayList<String>();
        for (var authority : AUTHORITIES) {
            for (int hour = 0; hour < HOURS; hour++) {
                var row = rows.get(authority);
                var set = row == null ? null : sets.get(row.sets().get(hour));
                var text = row == null ? "- ." : row.states().charAt(hour) + " " + row.marks().charAt(hour);
                if (set != null) {
                    assertThat(set.isApplied()).isTrue();
                    assertThat(set.isOlder()).isEqualTo(text.startsWith("O"));
                    assertThat(!set.otherTimes().isEmpty()).isEqualTo(text.endsWith("T"));
                    text += " " + set.models().stream().filter(model -> set.chosen().contains(model.id())).map(Runs.Model::identifier).sorted().toList();
                }
                result.add(authority + " " + hour + " " + text);
            }
        }
        return result;
    }

    // [utest->dsn~archive-newest~1]
    // [utest->dsn~archive-sets~1]
    // [utest->dsn~archive-overview~1]
    @Test
    void theSameSetsApplyInEachSequence() throws Exception {
        var seen = new TreeSet<Character>();
        for (int seed = 0; seed < SITUATIONS; seed++) {
            var random = new Random(seed);
            var loads = situation(random);
            var expected = new ArrayList<String>();
            for (var authority : AUTHORITIES) {
                for (int hour = 0; hour < HOURS; hour++) {
                    var text = expected(loads, authority, hour);
                    seen.add(text.charAt(0));
                    seen.add(text.charAt(2));
                    expected.add(authority + " " + hour + " " + text);
                }
            }
            for (int sequence = 0; sequence < 4; sequence++) {
                var archive = SERVERS.getFirst().put("r" + seed + "-" + sequence, List.of("EQ", "SSH", "TP"), Duration.ofHours(1));
                var actions = new ArrayList<Consumer<DeliveryArchives>>();
                loads.forEach(load -> actions.add(server -> send(server, archive, load.documents(), load.isDamaged)));
                actions.add(server -> send(server, archive, bases(), false));
                Collections.shuffle(actions, random);
                if (sequence < 3) {
                    for (int i = 0; i < actions.size(); i++) {
                        actions.get(i).accept(SERVERS.get(i % 2));
                    }
                } else {
                    // Each import arrives on the two servers, and all of them at the same time.
                    try (var threads = Executors.newVirtualThreadPerTaskExecutor()) {
                        var results = new ArrayList<Future<?>>();
                        for (var action : actions) {
                            SERVERS.forEach(server -> results.add(threads.submit(() -> action.accept(server))));
                        }
                        for (var result : results) {
                            result.get();
                        }
                    }
                }
                assertThat(answers(archive)).as("situation " + seed + ", sequence " + sequence).isEqualTo(expected);
            }
        }
        // The situations contain each state and each mark.
        assertThat(seen).containsExactlyInAnyOrder('C', 'O', 'I', '-', 'T', '.');
    }
}
