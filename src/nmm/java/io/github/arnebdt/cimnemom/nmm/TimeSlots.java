package io.github.arnebdt.cimnemom.nmm;

import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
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
 *
 * @param zone     the time zone in which a day starts
 * @param profiles the resolutions, by the short names of the profiles
 */
// [impl->dsn~time-slots~1]
record TimeSlots(ZoneId zone, Map<String, Resolution> profiles) {

    /** The length of a time slot. */
    enum Resolution {
        GLOBAL, DAILY, HOURLY, QUARTER_HOURLY;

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
    private static final ZoneId UTC = ZoneId.of("UTC");
    static final TimeSlots NONE = new TimeSlots(UTC, Map.of());
    private static final Node ZONE = WorkingData.property("timeZone");
    private static final Node RESOLUTION = WorkingData.property("timeResolution");
    private static final int MINUTES_OF_QUARTER = 15;

    static TimeSlots of(String zone, Map<String, String> profiles) {
        var resolutions = new TreeMap<String, Resolution>();
        profiles.forEach((profile, text) -> resolutions.put(profile, Resolution.of(text)));
        try {
            return new TimeSlots(zone == null ? UTC : ZoneId.of(zone), resolutions);
        } catch (DateTimeException e) {
            throw new VersionException(Code.INVALID, "This is not a time zone, for example Europe/Brussels: " + zone);
        }
    }

    /** Read the graph with the resolutions. */
    static TimeSlots of(Graph graph) {
        var profiles = new TreeMap<String, String>();
        graph.find(Node.ANY, RESOLUTION, Node.ANY).forEach(t ->
                profiles.put(t.getSubject().toString().replaceFirst("^" + Schemas.START, ""), WorkingData.text(t.getObject())));
        return of(WorkingData.value(graph, GRAPH, ZONE), profiles);
    }

    Graph graph() {
        var graph = GraphFactory.createDefaultGraph();
        graph.add(GRAPH, ZONE, NodeFactory.createLiteralString(zone.getId()));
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

    private boolean isSameSlot(Resolution resolution, Instant one, Instant other) {
        return start(resolution, one).equals(start(resolution, other));
    }

    private Instant start(Resolution resolution, Instant time) {
        // The hour with the change of the clock occurs two times. This type keeps the offset, thus the two hours are different.
        var local = time.atZone(zone);
        return switch (resolution) {
            case GLOBAL -> Instant.MIN;
            case DAILY -> local.toLocalDate().atStartOfDay(zone).toInstant();
            case HOURLY -> local.truncatedTo(ChronoUnit.HOURS).toInstant();
            case QUARTER_HOURLY -> local.truncatedTo(ChronoUnit.HOURS)
                    .plusMinutes(local.getMinute() / MINUTES_OF_QUARTER * MINUTES_OF_QUARTER).toInstant();
        };
    }

    private Instant end(Resolution resolution, Instant time) {
        var start = start(resolution, time).atZone(zone);
        return switch (resolution) {
            case GLOBAL -> Instant.MAX;
            case DAILY -> start.toLocalDate().plusDays(1).atStartOfDay(zone).toInstant();
            case HOURLY -> start.plusHours(1).toInstant();
            case QUARTER_HOURLY -> start.plusMinutes(MINUTES_OF_QUARTER).toInstant();
        };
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
        return resolution == null || resolution == Resolution.GLOBAL ? times
                : Stream.concat(times, Stream.of(start(resolution, data.start()), end(resolution, data.start())));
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
