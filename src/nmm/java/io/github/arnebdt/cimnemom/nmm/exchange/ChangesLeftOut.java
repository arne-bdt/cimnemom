package io.github.arnebdt.cimnemom.nmm.exchange;

import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.TimeSlots;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.apache.jena.graph.Node;

/**
 * Finds the changes of the branch that new data does not contain. A difference model contains only the exchanged versions before it. Often
 * its base is the data of a different time, and then the graph with the changes stays as it is. A full model can also be without the changes.
 *
 * <p>These changes do not stop an import, because they are not always correct for the new time. But the user must know about them.
 */
// [impl->dsn~changes-left-out~1]
public final class ChangesLeftOut {

    /** A longer header of an HTTP response is not safe. The exchange log contains the complete text. */
    private static final int MAX_HEADER = 4000;
    private static final String MORE = " The exchange log contains the complete text.";
    private static final Comparator<Part> ORDER = Comparator.comparing(Part::key);

    /** The new data that does not contain the changes, and if the changes applied to it before the import. */
    private static final class Found {
        private final Set<Part> newData = new TreeSet<>(ORDER);
        private boolean applied;
        /** All new data comes from full models. Nobody knows if their sender had the changes. */
        private boolean isComplete = true;

        private void add(Part part, boolean applies, boolean comesFromFullModel) {
            if (applies && !applied) {
                // The new data to which the changes applied is more important than all other new data.
                newData.clear();
                applied = true;
                isComplete = true;
            }
            if (applies == applied) {
                newData.add(part);
                isComplete &= comesFromFullModel;
            }
        }
    }

    /** Changed data with the same text. Thus a change of a complete week gives one text. */
    private record Group(String series, boolean applied, boolean isComplete, boolean isOnlyReplaced, boolean isReplaced) {
    }

    private final TimeSlots slots;
    private final Predicate<WorkingData> isResult;
    /** All data of the series that contain changes. The data of other series cannot be important. */
    private final Map<String, List<WorkingData>> series;
    private final Map<Part, Found> found = new LinkedHashMap<>();

    /**
     * @param newest   the working data of the branch before the import. The text can contain all its names.
     * @param isResult tells if a calculation makes some data. Then a user can make it again.
     */
    public ChangesLeftOut(Collection<WorkingData> newest, TimeSlots slots, Predicate<WorkingData> isResult) {
        this.slots = slots;
        this.isResult = isResult;
        var changed = newest.stream().filter(WorkingData::isChanged).map(data -> data.part().series()).collect(Collectors.toSet());
        this.series = changed.isEmpty() ? Map.of()
                : newest.stream().filter(data -> changed.contains(data.part().series())).collect(Collectors.groupingBy(data -> data.part().series()));
    }

    /** Test if a series contains changes. If not, the caller does not have to examine its new data. */
    public boolean isPossible(Part part) {
        return series.containsKey(part.series());
    }

    /**
     * Examine new data that goes to the branch.
     *
     * @param start       the scenario time or the start of the period, or null
     * @param base        the name of the data from which the difference models start, or null for a full model
     * @param isContained tells if the new data starts from this version of some data, or from a later one
     */
    public void examine(Part part, Instant start, Part base, Predicate<WorkingData> isContained) {
        var all = series.getOrDefault(part.series(), List.of());
        var before = all.stream().filter(data -> applies(data, start)).max(TimeSlots.best(start)).orElse(null);
        for (var data : all) {
            // A full model can also replace changed data that applies to no other time.
            boolean applies = data == before || data.part().equals(part);
            if ((applies || data.part().equals(base)) && isChanged(data) && !isContained.test(data)) {
                found.computeIfAbsent(data.part(), key -> new Found()).add(part, applies, base == null);
            }
        }
    }

    /** The result of a calculation is not the work of a person, if it did not replace an exchanged model. */
    private boolean isChanged(WorkingData data) {
        return data.isChanged() && (data.imported() != null || !isResult.test(data));
    }

    /** Data that describes the grid applies until newer data exists, also without a time resolution. */
    private boolean applies(WorkingData data, Instant time) {
        return slots.covers(data, time) || !data.hasPeriod() && slots.isStructure(data);
    }

    /**
     * The text for the user.
     *
     * @param replaced the names of all data that the import replaces
     * @return null if there is nothing to tell
     */
    public String text(Set<Node> replaced) {
        var groups = new LinkedHashMap<Group, List<Part>>();
        found.forEach((part, item) -> groups.computeIfAbsent(new Group(part.series(), item.applied, item.isComplete, item.newData.equals(Set.of(part)),
                replaced.contains(part.model())), key -> new ArrayList<>()).add(part));
        // The changes that applied until now are the most important ones.
        return groups.isEmpty() ? null : groups.entrySet().stream().sorted(Comparator.comparing(item -> !item.getKey().applied()))
                .map(item -> text(item.getKey(), item.getValue())).collect(Collectors.joining(" "));
    }

    private String text(Group group, List<Part> changed) {
        var changes = "The data " + names(changed) + " contained changes that did not come from an import. ";
        if (group.isOnlyReplaced()) {
            return changes + "The import replaced this data. " + (group.isComplete() ? "If the new models do not contain the changes, only the history contains them now."
                    : "Only the history contains the changes now.");
        }
        var newData = changed.stream().flatMap(part -> found.get(part).newData.stream().filter(other -> !other.equals(part))).distinct().toList();
        return changes + (group.isComplete() ? "The new full models for " + names(newData) + " possibly do not contain them" : "The new data " + names(newData) + " does not contain them")
                + (group.applied() ? ", but they applied to this time before the import. If they are still correct, make them again in the new data."
                        : ". They belong to a different time.")
                + (group.isReplaced() ? " The import also replaced the changed data. Only the history contains its changes now." : "");
    }

    private static String names(List<Part> parts) {
        return parts.stream().min(ORDER).orElseThrow().model() + (parts.size() == 1 ? "" : " and " + (parts.size() - 1) + " more");
    }

    /** A text for the header of a response. It contains only complete sentences. */
    public static String shorten(String text) {
        if (text.length() <= MAX_HEADER) {
            return text;
        }
        int end = text.lastIndexOf(". ", MAX_HEADER - MORE.length()) + 1;
        return text.substring(0, end) + MORE;
    }
}
