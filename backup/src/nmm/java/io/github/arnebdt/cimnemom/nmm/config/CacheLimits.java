package io.github.arnebdt.cimnemom.nmm.config;

import io.github.arnebdt.cimnemom.settings.Range;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

/**
 * How much the service keeps in memory from the store. After an entry goes away, the service reads or calculates it again.
 *
 * @param commits    the number of commits with the list of their working data
 * @param revisions  the number of old versions of single graphs
 * @param profiles   the number of different combinations of profiles and shapes
 * @param schemas    the number of different combinations of schemas
 * @param ruleSets   the number of commits with their rule sets
 * @param roles      the number of answers to the question if some data is a result
 * @param missingObjects the number of answers to the question which objects of a boundary are missing
 * @param queryTexts the size of all queries whose graphs the service knows. One character counts as one byte.
 */
// [impl->dsn~capability-limits~1]
public record CacheLimits(
        Integer commits,
        @DefaultValue("100000") int revisions,
        Integer profiles,
        Integer schemas,
        @DefaultValue("256") int ruleSets,
        @DefaultValue("100000") int roles,
        @DefaultValue("10000") int missingObjects,
        @DefaultValue("2MB") DataSize queryTexts) {

    public CacheLimits {
        long gigabytes = Range.javaMemory().toGigabytes();
        commits = Range.number("nmm.cache.commits", commits, atLeast(16, 16 * gigabytes), 1, 1_000_000);
        Range.number("nmm.cache.revisions", revisions, 1, 100_000_000);
        profiles = Range.number("nmm.cache.profiles", profiles, atLeast(8, 2 * gigabytes), 1, 100_000);
        schemas = Range.number("nmm.cache.schemas", schemas, atLeast(16, 2 * gigabytes), 1, 100_000);
        Range.number("nmm.cache.rule-sets", ruleSets, 1, 1_000_000);
        Range.number("nmm.cache.roles", roles, 1, 100_000_000);
        Range.number("nmm.cache.missing-objects", missingObjects, 1, 100_000_000);
        Range.size("nmm.cache.query-texts", queryTexts, Range.BYTE, DataSize.ofGigabytes(1));
    }

    /** A service with much memory keeps more. */
    static int atLeast(int minimum, long number) {
        return Math.clamp(number, minimum, 100_000);
    }
}
