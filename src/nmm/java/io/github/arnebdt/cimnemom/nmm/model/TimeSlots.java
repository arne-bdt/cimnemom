package io.github.arnebdt.cimnemom.nmm.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.Period;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAmount;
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
 * All times are in UTC. Only the end of a day needs a time zone, because a day can have 23 or 25 hours. A day starts at the
 * scenario time of its data.
 *
 * @param zone     the time zone for the length of a day
 * @param profiles the resolutions, by the short names of the profiles
 * @param types    the types of the profiles
 */
// [impl->dsn~time-slots~4]
public record TimeSlots(ZoneId zone, Map<String, Resolution> profiles, ProfileTypes types) {

    /** The length of a time slot. */
    public enum Resolution {
        GLOBAL(null), DAILY(Period.ofDays(1)), HOURLY(Duration.ofHours(1)), QUARTER_HOURLY(Duration.ofMinutes(15));

        /** The length of a slot, or null if there is only one slot. */
        private final TemporalAmount length;

        Resolution(TemporalAmount length) {
            this.length = length;
        }

        public static Resolution of(String text) {
            return Stream.of(values()).filter(value -> value.toString().equals(text)).findFirst().orElseThrow(() -> new VersionException(Code.INVALID,
                    "This is not a time resolution: " + text + ". Use one of " + Stream.of(values()).map(Resolution::toString).collect(Collectors.joining(", ")) + "."));
        }

        @Override
        public String toString() {
            return name().toLowerCase(java.util.Locale.ROOT).replace('_', '-');
        }
    }

    public static final Node GRAPH = NodeFactory.createURI("cgmes:time-resolutions");
    public static final TimeSlots NONE = new TimeSlots(ZoneOffset.UTC, Map.of(), ProfileTypes.NONE);
    private static final Node ZONE = WorkingData.property("timeZone");
    private static final Node RESOLUTION = WorkingData.property("timeResolution");

    /** @param zone the name of a time zone, or null for UTC */
    public static TimeSlots of(String zone, Map<String, String> profiles) {
        var resolutions = new TreeMap<String, Resolution>();
        profiles.forEach((profile, text) -> resolutions.put(profile, Resolution.of(text)));
        try {
            return new TimeSlots(zone == null ? ZoneOffset.UTC : ZoneId.of(zone), resolutions, ProfileTypes.NONE);
        } catch (DateTimeException e) {
            throw new VersionException(Code.INVALID, "This is not a time zone, for example Europe/Brussels: " + zone);
        }
    }

    /** Read the graph with the resolutions. */
    public static TimeSlots of(Graph graph) {
        var profiles = new TreeMap<String, String>();
        graph.find(Node.ANY, RESOLUTION, Node.ANY).forEach(t ->
                profiles.put(t.getSubject().toString().replaceFirst("^" + Schemas.START, ""), WorkingData.text(t.getObject())));
        return of(WorkingData.value(graph, GRAPH, ZONE), profiles);
    }

    public TimeSlots with(ProfileTypes others) {
        return new TimeSlots(zone, profiles, others);
    }

    /** The graph with the resolutions. The types have their own graph. */
    public Graph graph() {
        var graph = GraphFactory.createDefaultGraph();
        if (!zone.equals(ZoneOffset.UTC)) {
            graph.add(GRAPH, ZONE, NodeFactory.createLiteralString(zone.getId()));
        }
        profiles.forEach((profile, resolution) ->
                graph.add(NodeFactory.createURI(Schemas.START + profile), RESOLUTION, NodeFactory.createLiteralString(resolution.toString())));
        return graph;
    }

    /** The resolution of some data, or null. Boundaries and common data always apply to all times after their start. */
    public Resolution of(WorkingData data) {
        return data.part().kind() == Part.Kind.GRID ? profiles.get(data.part().profile()) : null;
    }

    /**
     * Tell if some data describes the grid and not the operation at one time. Only this data is important for a grid of the future.
     * The result of a calculation is never such data, but this class does not know the results.
     */
    // [impl->dsn~project-complete-models~5]
    public boolean isStructure(WorkingData data) {
        if (data.part().kind() != Part.Kind.GRID) {
            return true;
        }
        // Data for all times has no time of its own, whatever its type is. An example is the topology of a bus-branch grid.
        if (isGlobal(data)) {
            return true;
        }
        // The decision of an administrator is better than each assumption.
        var type = types.of(data.part().profile());
        return type != null ? type == ProfileType.STRUCTURAL : of(data) == null && !needsOtherProfile(data);
    }

    /** Without a resolution, such data can apply to one time only, for example SSH. An EQ can need a different EQ. */
    private static boolean needsOtherProfile(WorkingData data) {
        return data.links().stream().anyMatch(link -> link.part().kind() == Part.Kind.GRID && !link.part().profile().equals(data.part().profile()));
    }

    /**
     * Tell if the time selects some data. If not, the data applies only because of the links of other data, for example an EQ without a
     * resolution. Nothing refers to structural data that needs a different profile, for example SC. Thus its time selects it.
     */
    // [impl->dsn~workflow-tasks~3]
    public boolean isSelectedByTime(WorkingData data) {
        return !isStructure(data) || data.hasPeriod() || of(data) != null || needsOtherProfile(data);
    }

    public boolean isGlobal(WorkingData data) {
        return of(data) == Resolution.GLOBAL;
    }

    /** Test if some data can apply at a time. Data without a time always applies. */
    public boolean covers(WorkingData data, Instant time) {
        if (time == null || data.start() == null) {
            return true;
        }
        var resolution = of(data);
        if (data.hasPeriod()) {
            return !data.start().isAfter(time) && (data.end() != null ? data.end().isAfter(time) : resolution == null || isInSlot(resolution, data.start(), time));
        }
        return resolution == null ? data.start().equals(time) : isInSlot(resolution, data.start(), time);
    }

    /**
     * The times to which some data applies. The end is not a part of it. If the two are equal, the data applies only to this time.
     *
     * @param from  the start, or null if there is none
     * @param until the end, or null if there is none
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Applies(Instant from, Instant until) {
        private static final Applies ALWAYS = new Applies(null, null);
    }

    /** The times to which some data applies. */
    // [impl->dsn~context-interface~4]
    public Applies applies(WorkingData data) {
        var start = data.start();
        if (start == null) {
            return Applies.ALWAYS;
        }
        var resolution = of(data);
        boolean isSlot = resolution != null && resolution.length != null;
        if (data.hasPeriod()) {
            return new Applies(start, data.end() != null || !isSlot ? data.end() : end(resolution, start(resolution, start)));
        }
        if (data.part().kind() != Part.Kind.GRID) {
            return new Applies(start, null);
        }
        return resolution == null ? new Applies(start, start) : !isSlot ? Applies.ALWAYS : new Applies(start(resolution, start), end(resolution, start(resolution, start)));
    }

    private boolean isInSlot(Resolution resolution, Instant dataStart, Instant time) {
        if (resolution.length == null) {
            return true;
        }
        var start = start(resolution, dataStart);
        return !time.isBefore(start) && time.isBefore(end(resolution, start));
    }

    /** A period of one day needs the time zone. The result is in UTC again. */
    private Instant end(Resolution resolution, Instant start) {
        return start.atZone(zone).plus(resolution.length).toInstant();
    }

    /** The start of the slot of some data. A scenario time is often in the middle of an hour, but a day starts at its scenario time. */
    private static Instant start(Resolution resolution, Instant dataStart) {
        if (resolution == Resolution.DAILY) {
            return dataStart;
        }
        long seconds = resolution.length.get(ChronoUnit.SECONDS);
        return Instant.ofEpochSecond(Math.floorDiv(dataStart.getEpochSecond(), seconds) * seconds);
    }

    /** The times at which the selection of the data can change because of some data. */
    public Stream<Instant> changes(WorkingData data) {
        if (data.start() == null) {
            return Stream.empty();
        }
        var resolution = of(data);
        var times = Stream.of(data.start());
        if (data.end() != null) {
            times = Stream.concat(times, Stream.of(data.end()));
        }
        return resolution == null || resolution.length == null ? times
                : Stream.concat(times, Stream.of(start(resolution, data.start()), end(resolution, start(resolution, data.start()))));
    }

    /**
     * The best data comes last. This is the data with the last start that is not after the time. If all data starts later, it is the data
     * that starts first.
     */
    public static Comparator<WorkingData> best(Instant time) {
        return (one, other) -> {
            boolean isLater = isLater(one, time);
            if (isLater != isLater(other, time)) {
                return isLater ? -1 : 1;
            }
            var order = Comparator.comparing(WorkingData::start, Comparator.nullsFirst(Comparator.<Instant>naturalOrder()));
            return isLater ? order.compare(other, one) : order.compare(one, other);
        };
    }

    private static boolean isLater(WorkingData data, Instant time) {
        return time != null && data.start() != null && data.start().isAfter(time);
    }
}
