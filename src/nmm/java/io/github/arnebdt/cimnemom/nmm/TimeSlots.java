package io.github.arnebdt.cimnemom.nmm;

import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.sparql.graph.GraphFactory;

/**
 * The time resolutions of the profiles. The data of a profile applies to the complete time slot that contains its scenario time.
 * All time slots are in UTC.
 *
 * @param profiles the resolutions, by the short names of the profiles
 */
// [impl->dsn~time-slots~2]
record TimeSlots(Map<String, Resolution> profiles) {

    /** The length of a time slot. */
    enum Resolution {
        GLOBAL(null), DAILY(Duration.ofDays(1)), HOURLY(Duration.ofHours(1)), QUARTER_HOURLY(Duration.ofMinutes(15));

        /** The length of a slot, or null if there is only one slot. */
        private final Duration length;

        Resolution(Duration length) {
            this.length = length;
        }

        static Resolution of(String text) {
            return Stream.of(values()).filter(value -> value.toString().equals(text)).findFirst().orElseThrow(() -> new VersionException(Code.INVALID,
                    "This is not a time resolution: " + text + ". Use one of " + Stream.of(values()).map(Resolution::toString).collect(Collectors.joining(", ")) + "."));
        }

        @Override
        public String toString() {
            return name().toLowerCase(java.util.Locale.ROOT).replace('_', '-');
        }
    }

    static final Node GRAPH = NodeFactory.createURI("cgmes:time-resolutions");
    static final TimeSlots NONE = new TimeSlots(Map.of());
    private static final Node RESOLUTION = WorkingData.property("timeResolution");

    static TimeSlots of(Map<String, String> profiles) {
        var resolutions = new TreeMap<String, Resolution>();
        profiles.forEach((profile, text) -> resolutions.put(profile, Resolution.of(text)));
        return new TimeSlots(resolutions);
    }

    /** Read the graph with the resolutions. */
    static TimeSlots of(Graph graph) {
        var profiles = new TreeMap<String, String>();
        graph.find(Node.ANY, RESOLUTION, Node.ANY).forEach(t ->
                profiles.put(t.getSubject().toString().replaceFirst("^" + Schemas.START, ""), WorkingData.text(t.getObject())));
        return of(profiles);
    }

    Graph graph() {
        var graph = GraphFactory.createDefaultGraph();
        profiles.forEach((profile, resolution) ->
                graph.add(NodeFactory.createURI(Schemas.START + profile), RESOLUTION, NodeFactory.createLiteralString(resolution.toString())));
        return graph;
    }

    /** The resolution of some data, or null. Boundaries and common data always apply to all times after their start. */
    Resolution of(WorkingData data) {
        return data.part().kind() == Part.Kind.GRID ? profiles.get(data.part().profile()) : null;
    }

    boolean isGlobal(WorkingData data) {
        return of(data) == Resolution.GLOBAL;
    }

    /** Test if some data can apply at a time. Data without a time always applies. */
    boolean covers(WorkingData data, Instant time) {
        if (time == null || data.start() == null) {
            return true;
        }
        var resolution = of(data);
        if (data.hasPeriod()) {
            return !data.start().isAfter(time) && (data.end() != null ? data.end().isAfter(time) : resolution == null || isSameSlot(resolution, data.start(), time));
        }
        return resolution == null ? data.start().equals(time) : isSameSlot(resolution, data.start(), time);
    }

    private static boolean isSameSlot(Resolution resolution, Instant one, Instant other) {
        return start(resolution, one).equals(start(resolution, other));
    }

    private static Instant start(Resolution resolution, Instant time) {
        if (resolution.length == null) {
            return Instant.MIN;
        }
        long seconds = resolution.length.toSeconds();
        return Instant.ofEpochSecond(Math.floorDiv(time.getEpochSecond(), seconds) * seconds);
    }

    /** The times at which the selection of the data can change because of some data. */
    Stream<Instant> changes(WorkingData data) {
        if (data.start() == null) {
            return Stream.empty();
        }
        var resolution = of(data);
        var times = Stream.of(data.start());
        if (data.end() != null) {
            times = Stream.concat(times, Stream.of(data.end()));
        }
        return resolution == null || resolution.length == null ? times
                : Stream.concat(times, Stream.of(start(resolution, data.start()), start(resolution, data.start()).plus(resolution.length)));
    }

    /**
     * The best data comes last. This is the data with the last start that is not after the time. If all data starts later, it is the data
     * that starts first.
     */
    static Comparator<WorkingData> best(Instant time) {
        return (one, other) -> {
            boolean isLater = isLater(one, time);
            if (isLater != isLater(other, time)) {
                return isLater ? -1 : 1;
            }
            var order = Comparator.comparing(WorkingData::start, Comparator.nullsFirst(Comparator.naturalOrder())).compare(one, other);
            return isLater ? -order : order;
        };
    }

    private static boolean isLater(WorkingData data, Instant time) {
        return time != null && data.start() != null && data.start().isAfter(time);
    }
}
