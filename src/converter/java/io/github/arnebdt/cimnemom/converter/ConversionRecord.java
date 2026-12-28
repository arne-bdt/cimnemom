package io.github.arnebdt.cimnemom.converter;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The record of one conversion: all values that are not the same after the way back, and the reasons.
 * docs/design/conversion.md describes the file format.
 *
 * @param file         the name of the source file
 * @param rules        the version of the rules
 * @param target       null if the rules make no file from this source
 * @param dependencies the other files that the conversion used
 * @param header       all statements in the header of the source
 * @param identifiers  the identifiers that are not equal in the two files: the one in the target, then the one in the source
 * @param restore      the statements that the way back does not give, or gives with a different value
 */
// [impl->dsn~conversion-record~1]
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ConversionRecord(String file, ModelKind kind, String from, String to, String options, int rules, Model source, Model target,
        List<Model> dependencies, List<Property> header, List<Entry> entries, Map<String, String> identifiers, List<Restore> restore) {
    /**
     * One file.
     *
     * @param model    the identifier in the header
     * @param checksum SHA-256 of the bytes, only for files that the converter read
     * @param content  a hash value of all statements without the header. The sequence has no effect
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Model(ModelKind kind, String model, String checksum, String content) {
    }

    /**
     * One fact, or many equal facts.
     *
     * @param items the objects, if they are important for a user
     */
    public record Entry(Rule rule, EntryKind kind, String message, int count, List<Item> items) {
    }

    /** One object or statement. The identifier is from the source file. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Item(String object, String property, String before, String after) {
    }

    /**
     * The difference between an object of the source and the same object after the way back.
     *
     * @param object   the identifier in the source
     * @param type     the class in the source, or null if the source does not contain the object
     * @param defined  true if the source defines the object with rdf:ID
     * @param absent   true if the way back does not give this object
     * @param original the statements of the source that the way back does not give
     * @param computed the statements that only the way back gives
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Restore(String object, String type, boolean defined, boolean absent, List<Property> original, List<Property> computed) {
    }

    /** @return the same record with one more entry */
    ConversionRecord with(Entry entry) {
        var all = new java.util.ArrayList<>(entries);
        all.add(entry);
        return new ConversionRecord(file, kind, from, to, options, rules, source, target, dependencies, header, List.copyOf(all), identifiers, restore);
    }

    /** @return the number of entries of a kind, with equal facts counted separately */
    public int count(EntryKind kind) {
        return entries.stream().filter(entry -> entry.kind() == kind).mapToInt(Entry::count).sum();
    }
}
