package io.github.arnebdt.cimnemom.store.query;

/**
 * The limits for the results of the functions in a query. All queries, updates and shapes of a process use the same ones.
 *
 * @param textSize the largest number of characters of a text that a function makes
 * @param digits   the largest number of digits of a number that a multiplication makes
 * @param remembered the largest number of characters of a value that Jena remembers for later queries
 */
// [impl->dsn~function-limits~2]
public record QueryLimits(long textSize, int digits, long remembered) {

    private static volatile QueryLimits current = new QueryLimits(16 << 20, 10_000, 1 << 10);

    /** A service calls this one time, before its first query. */
    public static void configure(QueryLimits limits) {
        current = limits;
    }

    static QueryLimits current() {
        return current;
    }
}
