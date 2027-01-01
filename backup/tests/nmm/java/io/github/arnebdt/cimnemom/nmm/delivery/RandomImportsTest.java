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
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Nobody notices an incorrect choice of a set. Thus this test compares the archive with a second, very simple calculation, for random imports. They
 * overlap, and they have missing, truncated and damaged files, quarter hours, and headers with an incorrect end. Somebody deletes some of them. Each
 * situation arrives in some sequences, and on two servers at the same time.
 */
class RandomImportsTest {

    private static final int SITUATIONS = 14;
    /** The period has 6 hours with 4 quarters. */
    private static final int TIMES = 24;
    private static final int YEAR = 4 * 24 * 365;
    private static final int FAR = 10 * YEAR;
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
                "nmm.archive.profiles.TP", "Topology", "nmm.archive.profiles-without-own-set", "EQ");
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
        CUT,
        /** The end of a difference model is missing, and this part contained its time. */
        CUT_BEFORE_THE_TIME
    }

    /** @param time a number of quarter hours */
    private record Place(String authority, String profile, int time) {
    }

    /**
     * @param length      the quarter hours until the end in the header, or null
     * @param named       for a TP: the time of the SSH that the header names, or null
     * @param isCorrected for an SSH: the import also has a newer version of it
     */
    private record Sent(Kind kind, Integer length, Integer named, boolean isCorrected) {
        private boolean isLost() {
            return kind == Kind.CUT_BEFORE_THE_TIME;
        }

        private boolean isReadable() {
            return kind == Kind.FULL || kind == Kind.DIFFERENCE;
        }
    }

    /**
     * One import.
     *
     * @param number    the creation time. A larger number is newer.
     * @param unit      the quarter hours from one time to the next one, for this sender
     * @param files     the files that arrived
     * @param isDamaged true if it has a ZIP archive that nobody can read
     * @param wanted    the times of the sender for each authority, also if no file arrived
     * @param isDeleted true if somebody deletes the import later
     */
    private record Load(int number, int unit, Map<Place, Sent> files, boolean isDamaged, Map<String, TreeSet<Integer>> wanted, boolean isDeleted) {

        private boolean isUncertain() {
            return isDamaged || files.values().stream().anyMatch(Sent::isLost);
        }

        /** The times for which the import has a file with a known time. */
        private TreeSet<Integer> times(String authority, String profile) {
            return files.entrySet().stream().filter(entry -> !entry.getValue().isLost()).map(Map.Entry::getKey).filter(place -> place.authority.equals(authority) && place.profile.equals(profile))
                    .map(Place::time).collect(Collectors.toCollection(TreeSet::new));
        }

        private TreeSet<Integer> times(String authority) {
            return PROFILES.stream().flatMap(profile -> times(authority, profile).stream()).collect(Collectors.toCollection(TreeSet::new));
        }

        private Sent file(String authority, String profile, int time) {
            return files.get(new Place(authority, profile, time));
        }

        private String identifier(Place place) {
            return first(number, place) + (files.get(place).isCorrected ? "new" : "");
        }

        /** The identifier of the first version. */
        private static String first(int number, Place place) {
            return number + place.authority.substring(place.authority.lastIndexOf('/') + 1) + place.profile + place.time;
        }

        private List<String> documents() {
            var result = new ArrayList<String>();
            files.forEach((place, file) -> {
                var time = at(place.time).toString();
                var created = DAY.minusSeconds(100_000L - number).toString();
                var id = first(number, place);
                var needs = file.named == null ? new String[]{equipment(place.authority)} : new String[]{equipment(place.authority), first(number, new Place(place.authority, "SSH", file.named))};
                var base = "base" + place.authority + place.profile;
                result.add(switch (file.kind) {
                    case FULL, CUT -> {
                        var data = String.valueOf(number);
                        var full = file.length == null ? Files.full(id, place.authority, place.profile, time, created, data, needs)
                                : Files.dataset(id, place.authority, place.profile, time, at(place.time + file.length).toString(), created, data, needs);
                        yield file.kind == Kind.FULL ? full : full.substring(0, full.length() - 12);
                    }
                    case DIFFERENCE -> Files.difference(id, base, created, "<md:Model.scenarioTime>" + time + "</md:Model.scenarioTime>"
                            + (file.named == null ? "" : Stream.of(needs).map(need -> "<md:Model.DependentOn rdf:resource=\"urn:uuid:" + need + "\"/>").collect(Collectors.joining())));
                    case CUT_BEFORE_THE_TIME -> {
                        var full = Files.difference(id, base, created, Files.more(place.authority, place.profile, time));
                        yield full.substring(0, full.indexOf("<md:Model.modelingAuthoritySet>"));
                    }
                });
                if (file.isCorrected) {
                    result.add(result.getLast().replace("urn:uuid:" + id + "\"", "urn:uuid:" + id + "new\"").replace(created, created.replace("Z", ".5Z"))
                            .replace("</md:FullModel>", "<md:Model.Supersedes rdf:resource=\"urn:uuid:" + id + "\"/></md:FullModel>")
                            .replace("</dcat:Dataset>", "<dcat:previousVersion rdf:resource=\"urn:uuid:" + id + "\"/></dcat:Dataset>"));
                }
            });
            return result;
        }
    }

    private static Instant at(int time) {
        return DAY.plus(Duration.ofMinutes(15L * time));
    }

    private static String equipment(String authority) {
        return "eq" + authority.substring(authority.length() - 5);
    }

    /** The equipment, and the bases of all differences. They are for a different day. */
    private static List<String> bases() {
        var result = new ArrayList<String>();
        for (var authority : AUTHORITIES) {
            result.add(Files.full(equipment(authority), authority, "EQ", "2025-01-01T00:00:00Z", "2025-01-01T00:00:00Z", "1"));
            for (var profile : PROFILES) {
                result.add(Files.full("base" + authority + profile, authority, profile, "2025-06-01T00:00:00Z", "2025-01-01T00:00:00Z", "1", equipment(authority)));
            }
        }
        return result;
    }

    private static List<Load> situation(Random random) {
        var result = new ArrayList<Load>();
        int unit = random.nextInt(3) == 0 ? 1 : 4;
        // The end in each header: absent, correct, one year later, or not equal in all files.
        int ends = random.nextInt(5);
        // Some senders make one import for each time.
        boolean isSingle = random.nextInt(3) == 0;
        int errors = random.nextInt(3) * 8;
        int absent = random.nextInt(2) * 10;
        // In many grid models, a TP names its SSH. The sender can use one SSH for some TP, or have an error.
        int names = random.nextInt(4);
        int corrections = random.nextInt(2) * 20;
        int imports = isSingle ? TIMES / 4 : 2 + random.nextInt(3);
        for (int number = 0; number < imports; number++) {
            var files = new LinkedHashMap<Place, Sent>();
            var wanted = new HashMap<String, TreeSet<Integer>>();
            int first = isSingle ? number * unit : random.nextInt(3) * 4;
            int last = isSingle ? first + 1 : unit == 1 ? first + 8 : TIMES;
            if (isSingle && random.nextInt(8) == 0) {
                // This import did not arrive.
                continue;
            }
            for (var authority : AUTHORITIES) {
                for (var profile : PROFILES) {
                    // Each profile can have its own distance between two times.
                    int step = random.nextInt(6) == 0 ? 2 * unit : unit;
                    for (int time = first; time < last; time += step) {
                        wanted.computeIfAbsent(authority, key -> new TreeSet<>()).add(time);
                        Integer length = switch (ends) {
                            case 0, 1 -> null;
                            case 2 -> step;
                            case 3 -> YEAR;
                            default -> new Integer[]{null, step, 2 * step, YEAR}[random.nextInt(4)];
                        };
                        int chance = random.nextInt(100);
                        if (random.nextInt(100) < absent) {
                            continue;
                        }
                        // A header without an end can also be a difference model.
                        var kind = chance < errors / 2 ? random.nextInt(3) == 0 ? Kind.CUT_BEFORE_THE_TIME : Kind.CUT : chance > 85 && length == null ? Kind.DIFFERENCE : Kind.FULL;
                        files.put(new Place(authority, profile, time), new Sent(kind, kind == Kind.CUT_BEFORE_THE_TIME ? null : length,
                                profile.equals("TP") && names > 1 ? names == 2 || random.nextInt(4) > 0 ? (Integer) time : (Integer) Math.max(first, time - unit) : null,
                                profile.equals("SSH") && kind == Kind.FULL && random.nextInt(100) < corrections));
                    }
                }
            }
            result.add(new Load(number, unit, files, random.nextInt(5) == 0, wanted, random.nextInt(8) == 0));
        }
        return result;
    }

    // The second calculation. It looks at one quarter hour after the other, and knows nothing about the tables.

    private static int distance(Collection<Integer> times) {
        return times.stream().flatMap(one -> times.stream().filter(other -> other > one).map(other -> other - one)).min(Comparator.naturalOrder()).orElse(FAR);
    }

    /** The end in the header is a fact: no file of this authority is for a time before the end of a different one. */
    private static boolean isCertain(Load load, String authority, String profile, int time) {
        boolean isPossible = PROFILES.stream().allMatch(other -> load.times(authority, other).stream().allMatch(start -> {
            var next = load.times(authority, other).higher(start);
            var length = load.file(authority, other, start).length;
            return next == null || length == null || start + length <= next;
        }));
        var length = load.file(authority, profile, time).length;
        return isPossible && length != null && length < YEAR;
    }

    /** The first time at which the file does not apply any more. */
    private static int end(Load load, String authority, String profile, int time) {
        var length = load.file(authority, profile, time).length;
        int header = length == null ? FAR : time + length;
        return isCertain(load, authority, profile, time) ? header : Math.min(header, time + distance(load.times(authority, profile)));
    }

    /** The time of the file that a profile uses at one time, or null. */
    private static Integer source(Load load, String authority, String profile, int time) {
        var before = load.times(authority, profile).floor(time);
        if (before == null || time >= end(load, authority, profile, before)) {
            return null;
        }
        // A file that nobody could get can be the one for this time.
        boolean isAssumption = before != time && !isCertain(load, authority, profile, before) && load.file(authority, profile, before).isReadable();
        return isAssumption && load.isUncertain() ? null : before;
    }

    /** What one import has for one time. */
    private record Used(Load load, int start, Map<String, Integer> files, boolean isUsable, char mark) {
        private List<String> names(String authority) {
            return files.entrySet().stream().map(file -> "urn:uuid:" + load.identifier(new Place(authority, file.getKey(), file.getValue()))).sorted().toList();
        }
    }

    private static Used used(Load load, String authority, int time, int usual) {
        var starts = load.times(authority);
        var start = starts.floor(time);
        if (start == null) {
            return null;
        }
        var files = new TreeMap<String, Integer>();
        for (var profile : PROFILES) {
            var source = source(load, authority, profile, start);
            if (source != null) {
                files.put(profile, source);
            }
        }
        boolean hasEnd = files.entrySet().stream().anyMatch(file -> isCertain(load, authority, file.getKey(), file.getValue()));
        int end = files.entrySet().stream().mapToInt(file -> end(load, authority, file.getKey(), file.getValue())).min().orElseThrow();
        if (time >= Math.min(end, start + Math.min(4, hasEnd ? 4 : distance(starts)))) {
            return null;
        }
        // A TP belongs to the SSH in its header.
        Integer ssh = files.get("SSH");
        Integer tp = files.get("TP");
        var topology = tp == null ? null : load.file(authority, "TP", tp);
        Integer named = topology == null || !topology.isReadable() ? null : topology.named;
        var hypothesis = named == null ? null : load.file(authority, "SSH", named);
        boolean isTogether = named == null || hypothesis != null && hypothesis.isReadable() && named.equals(ssh);
        boolean isOldVersion = named != null && isTogether && hypothesis.isCorrected;
        // The TP for this time names an SSH of a different time. Then this is no assumption.
        boolean isProved = named != null && tp == start && isTogether && !isOldVersion;
        boolean isOther = files.entrySet().stream().anyMatch(file -> !file.getValue().equals(start) && !(isProved && file.getKey().equals("SSH")) && load.file(authority, file.getKey(), file.getValue()).isReadable()
                && !isCertain(load, authority, file.getKey(), file.getValue()));
        boolean hasOpenEnd = files.entrySet().stream().anyMatch(file -> load.file(authority, file.getKey(), file.getValue()).isReadable() && !isCertain(load, authority, file.getKey(), file.getValue()));
        boolean isLong = load.isUncertain() && hasOpenEnd || time >= start + usual;
        return new Used(load, start, files, isTogether && files.size() == PROFILES.size() && files.entrySet().stream().allMatch(file -> load.file(authority, file.getKey(), file.getValue()).isReadable()),
                isOther ? 'T' : isOldVersion ? 'S' : isLong ? 'L' : '.');
    }

    /** The answer for one quarter hour of one authority. */
    private record Answer(char state, char mark, List<String> names) {
        private static final Answer NOTHING = new Answer('-', '.', List.of());
    }

    /** Only the starts of sets tell the usual distance. */
    private static int usual(List<Load> loads, String authority) {
        return distance(loads.stream().flatMap(load -> load.times(authority).stream()).collect(Collectors.toSet()));
    }

    private static Answer expected(List<Load> loads, String authority, int time) {
        int usual = usual(loads, authority);
        var all = loads.stream().map(load -> used(load, authority, time, usual)).filter(Objects::nonNull).toList();
        if (all.isEmpty()) {
            return Answer.NOTHING;
        }
        // The numbers become larger, thus the last one is the newest.
        var usable = all.reversed().stream().filter(Used::isUsable).findFirst().orElse(null);
        return usable == null ? new Answer('I', '.', List.of()) : new Answer(usable == all.getLast() ? 'C' : 'O', usable.mark, usable.names(authority));
    }

    /** The state and the mark of a longer step. */
    private static String expected(List<Load> loads, String authority, int time, int step) {
        int begin = time;
        var starts = loads.stream().flatMap(load -> load.times(authority).stream()).collect(Collectors.toCollection(TreeSet::new));
        var first = starts.ceiling(time);
        int usual = usual(loads, authority);
        if (first != null && first < time + step && usual >= step && loads.stream().anyMatch(load -> load.times(authority).contains(first)
                && IntStream.range(first, first + step).allMatch(part -> { var used = used(load, authority, part, usual); return used != null && used.start == first; }))) {
            // The set is as long as the step.
            begin = first;
        }
        var answers = IntStream.range(begin, time + step).mapToObj(part -> expected(loads, authority, part)).toList();
        boolean isEmpty = IntStream.range(time, time + step).allMatch(part -> expected(loads, authority, part).state == '-');
        char state = answers.stream().map(answer -> answer.state == '-' ? 'P' : answer.state).max(Comparator.comparing("COPI"::indexOf)).orElseThrow();
        char mark = answers.stream().map(Answer::mark).max(Comparator.comparing(".LST"::indexOf)).orElseThrow();
        return isEmpty ? "-." : "" + state + mark;
    }

    private static UUID send(DeliveryArchives server, DeliveryArchive archive, List<String> documents, boolean isDamaged) {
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
            return run;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Map<String, Sets.Row> overview(DeliveryArchive archive, int step) {
        return SERVERS.getFirst().overview(archive, DAY, at(TIMES), Duration.ofMinutes(15L * step), null, ALL).authorities().stream().collect(Collectors.toMap(Sets.Row::authority, row -> row));
    }

    private static void compare(DeliveryArchive archive, List<Load> loads, Random random) {
        var empty = new Sets.Row(null, "-".repeat(TIMES), ".".repeat(TIMES), Collections.nCopies(TIMES, null), List.of());
        for (int step : List.of(1, 2, 4)) {
            var rows = overview(archive, step);
            for (var authority : AUTHORITIES) {
                var row = rows.getOrDefault(authority, empty);
                var expected = IntStream.range(0, TIMES / step).mapToObj(i -> expected(loads, authority, i * step, step)).toList();
                assertThat(IntStream.range(0, TIMES / step).mapToObj(i -> "" + row.states().charAt(i) + row.marks().charAt(i)).toList()).as("step " + step + ", " + authority).isEqualTo(expected);
            }
        }
        var rows = overview(archive, 1);
        for (int i = 0; i < 4; i++) {
            int time = random.nextInt(TIMES);
            var authority = AUTHORITIES.get(random.nextInt(AUTHORITIES.size()));
            var row = rows.getOrDefault(authority, empty);
            var expected = expected(loads, authority, time);
            var set = SERVERS.getLast().sets(archive, at(time), at(time + 1), authority, ALL).stream().filter(Sets.Set::isApplied).findFirst().orElse(null);
            assertThat(set == null ? List.of() : set.models().stream().filter(model -> set.chosen().contains(model.id())).map(Runs.Model::identifier).sorted().toList())
                    .as("files at " + time + ", " + authority).isEqualTo(expected.names);
            if (set != null) {
                assertThat(row.sets().get(time)).isEqualTo(set.id());
                assertThat(set.isOlder()).isEqualTo(expected.state == 'O');
                boolean isAssumed = !set.otherTimes().isEmpty() || !set.oldVersions().isEmpty() || set.assumedFrom() != null && set.assumedFrom().isBefore(at(time + 1));
                assertThat(isAssumed).as("mark of the set").isEqualTo(expected.mark != '.');
            }
        }
    }

    /**
     * This does not use the second calculation. It only knows what the senders wanted to send, and what arrived. If the newest import for a time lost
     * something, the user must see it.
     */
    private static void nothingIsHidden(DeliveryArchive archive, List<Load> loads) {
        var rows = overview(archive, 1);
        var newer = SERVERS.getFirst().overview(archive, DAY, at(TIMES), Duration.ofHours(1), null, ALL).newerImports();
        for (var authority : AUTHORITIES) {
            var received = loads.stream().flatMap(load -> load.times(authority).stream()).collect(Collectors.toCollection(TreeSet::new));
            for (int i = 0; i < TIMES; i++) {
                int time = i;
                var newest = loads.reversed().stream().filter(load -> slot(load, authority, time) != null).findFirst().orElse(null);
                if (newest == null) {
                    continue;
                }
                int slot = slot(newest, authority, time);
                boolean isClean = rows.containsKey(authority) && rows.get(authority).states().charAt(time) == 'C' && rows.get(authority).marks().charAt(time) == '.';
                var files = PROFILES.stream().map(profile -> newest.file(authority, profile, slot)).toList();
                // The headers of all files for this time are there, and tell the complete period. Then the damaged archive contains only other data.
                boolean isProved = PROFILES.stream().allMatch(profile -> isProved(newest, authority, profile, slot, time));
                if (newest.isDamaged && !isProved || files.stream().anyMatch(file -> file != null && !file.isReadable())) {
                    assertThat(isClean && newer.count() == 0).as("a lost file at " + time + ", " + authority).isFalse();
                } else if (files.stream().anyMatch(Objects::nonNull) && PROFILES.stream().anyMatch(profile -> newest.file(authority, profile, slot) == null && !isProved(newest, authority, profile, slot, time))) {
                    // Only one of the files arrived, and no header tells that an earlier file applies.
                    assertThat(isClean).as("an absent file at " + time + ", " + authority).isFalse();
                }
                if (received.floor(time) != null && received.floor(time) + newest.unit <= time && distance(received) == newest.unit) {
                    // Nothing arrived for this time, and other times show the usual distance.
                    assertThat(isClean).as("an absent time at " + time + ", " + authority).isFalse();
                }
            }
        }
    }

    /** The header of a file for this time, or for an earlier one, tells that the file applies. Or the TP for this time names an earlier SSH. */
    private static boolean isProved(Load load, String authority, String profile, int slot, int time) {
        var topology = load.file(authority, "TP", slot);
        if (profile.equals("SSH") && topology != null && topology.isReadable() && topology.named != null) {
            var hypothesis = load.file(authority, "SSH", topology.named);
            return hypothesis != null && hypothesis.isReadable();
        }
        var start = load.times(authority, profile).floor(slot);
        var file = start == null ? null : load.file(authority, profile, start);
        return file != null && file.isReadable() && file.length != null && start + file.length > time;
    }

    /** The start of the period for which an import wanted to send files, or null. */
    private static Integer slot(Load load, String authority, int time) {
        var start = load.wanted.getOrDefault(authority, new TreeSet<>()).floor(time);
        return start == null || start + load.unit <= time ? null : start;
    }

    private static void examine(int seed, Set<String> seen) throws Exception {
        var random = new Random(seed);
        var all = situation(random);
        var loads = all.stream().filter(load -> !load.isDeleted).toList();
        for (var authority : AUTHORITIES) {
            IntStream.range(0, TIMES).mapToObj(time -> expected(loads, authority, time, 1)).forEach(seen::add);
            IntStream.range(0, TIMES / 4).mapToObj(time -> expected(loads, authority, 4 * time, 4)).forEach(seen::add);
        }
        for (int sequence = 0; sequence < 4; sequence++) {
            var archive = SERVERS.getFirst().put("r" + seed + "-" + sequence, List.of("EQ", "SSH", "TP"), Duration.ofHours(1));
            var deletions = new ConcurrentLinkedQueue<UUID>();
            var actions = new ArrayList<Consumer<DeliveryArchives>>();
            all.forEach(load -> actions.add(server -> {
                var run = send(server, archive, load.documents(), load.isDamaged);
                if (load.isDeleted) {
                    deletions.add(run);
                }
            }));
            actions.add(server -> send(server, archive, bases(), false));
            Collections.shuffle(actions, random);
            if (sequence < 3) {
                for (int i = 0; i < actions.size(); i++) {
                    actions.get(i).accept(SERVERS.get(i % 2));
                    // Other imports arrive before and after the deletion.
                    if (random.nextBoolean() && !deletions.isEmpty()) {
                        SERVERS.get(i % 2).delete(archive, deletions.remove(), EVERYTHING);
                    }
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
            for (var run : deletions) {
                SERVERS.getFirst().delete(archive, run, EVERYTHING);
            }
            try {
                compare(archive, loads, random);
                nothingIsHidden(archive, loads);
            } catch (AssertionError e) {
                throw new AssertionError("Situation " + seed + ", sequence " + sequence + ": " + e.getMessage() + "\n" + loads.stream().map(Load::toString).collect(Collectors.joining("\n")), e);
            }
        }
    }

    // [utest->dsn~archive-newest~1]
    // [utest->dsn~archive-sets~1]
    // [utest->dsn~archive-overview~1]
    // [utest->dsn~archive-marks~1]
    // [utest->dsn~archive-newer-imports~1]
    @Test
    @Tag("long")
    void theSameSetsApplyInEachSequence() throws Exception {
        var seen = ConcurrentHashMap.<String>newKeySet();
        try (var threads = Executors.newFixedThreadPool(Integer.getInteger("situations.threads", 2))) {
            var results = new ArrayList<Future<?>>();
            // With -Dsituations=600, this test needs approximately 10 minutes.
            for (int i = 0; i < Integer.getInteger("situations", SITUATIONS); i++) {
                int seed = i + Integer.getInteger("situations.first", 0);
                results.add(threads.submit(() -> {
                    examine(seed, seen);
                    return null;
                }));
            }
            var problems = new ArrayList<String>();
            for (var result : results) {
                try {
                    result.get();
                } catch (ExecutionException e) {
                    problems.add(e.getCause().toString());
                }
            }
            var first = problems.stream().limit(5).collect(Collectors.joining("\n"));
            assertThat(problems).as("%s: %s", problems.stream().map(text -> text.lines().findFirst().orElse("")).toList(), first).isEmpty();
        }
        // The situations contain each state and each mark.
        assertThat(seen).contains("C.", "CT", "CS", "CL", "O.", "OL", "I.", "-.", "PL");
    }
}
