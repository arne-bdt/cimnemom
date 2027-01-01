package io.github.arnebdt.cimnemom.core.grid;

import io.github.arnebdt.cimnemom.core.api.Change;
import io.github.arnebdt.cimnemom.core.api.Part;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** The forms in which the pages get grids and changes. The README of core/server shows an example of each one. */
public final class Answers {

    /** What happened to a part or to an object. */
    public enum Kind {
        NEW, CHANGED, DELETED
    }

    /** @param name can be null */
    public record ObjectName(String id, String name, String type) {
    }

    /**
     * @param about the description in the schema. It can be null
     * @param unit  can be null
     */
    public record PropertyName(String id, String name, String about, String unit) {
    }

    /** @param object the identifier if the value is a reference, or null */
    public record Value(String text, String object) {
    }

    public record EntryAnswer(Part part, Instant from, Instant until, UUID version) {
    }

    public record TypeCount(String type, int count) {
    }

    public record ObjectList(int total, List<ObjectName> objects) {
    }

    public record ObjectAnswer(ObjectName object, List<PartAnswer> parts) {
    }

    public record PartAnswer(Part part, Instant from, Instant until, List<PropertyAnswer> properties) {
    }

    public record PropertyAnswer(PropertyName property, String kind, List<Value> choices, List<Value> values) {
    }

    /** @param checks all checks that examined the change, also without a finding */
    public record PreviewAnswer(int number, List<PartChange> changes, List<ConflictAnswer> conflicts, List<CheckAnswer> checks) {
    }

    /** @param more the number of changed objects that the list does not contain */
    public record PartChange(Part part, Instant from, Instant until, Kind kind, int statements, int more, List<ObjectChange> objects) {
    }

    public record ObjectChange(ObjectName object, Kind kind, List<PropertyChange> properties) {
    }

    public record PropertyChange(PropertyName property, List<Value> before, List<Value> after) {
    }

    /** @param savedBy the change with the saved value, or null */
    public record ConflictAnswer(Part part, Instant from, Instant until, ObjectName object, Change savedBy, List<PropertyConflict> properties) {
    }

    public record PropertyConflict(PropertyName property, List<Value> before, List<Value> saved, List<Value> mine) {
    }

    public record CheckAnswer(String check, boolean required, List<FindingAnswer> findings) {
    }

    public record FindingAnswer(String code, Map<String, String> values, Instant from, Instant until, List<ObjectName> objects) {
    }

    private Answers() {
    }
}
