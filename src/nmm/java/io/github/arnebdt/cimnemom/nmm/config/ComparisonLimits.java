package io.github.arnebdt.cimnemom.nmm.config;

import io.github.arnebdt.cimnemom.settings.Range;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The limits for the comparison of two contexts.
 *
 * @param maxStatements   the largest number of different statements. Two contexts with more of them have almost nothing in common.
 * @param cacheStatements the number of differences and graphs in all comparisons in memory. The newest comparison always stays.
 * @param kept            the number of comparisons in memory
 */
// [impl->dsn~capability-limits~1]
public record ComparisonLimits(
        @DefaultValue("500000") int maxStatements,
        Integer cacheStatements,
        @DefaultValue("100") int kept) {

    public ComparisonLimits {
        Range.number("nmm.comparisons.max-statements", maxStatements, 1, 100_000_000);
        cacheStatements = Range.number("nmm.comparisons.cache-statements", cacheStatements,
                Math.clamp(250_000 * Range.javaMemory().toGigabytes(), 500_000, 1_000_000_000), 1, 1_000_000_000);
        Range.number("nmm.comparisons.kept", kept, 1, Range.MANY);
    }
}
