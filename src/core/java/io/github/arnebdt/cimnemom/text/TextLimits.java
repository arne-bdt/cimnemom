package io.github.arnebdt.cimnemom.text;

/**
 * The limits for each text that a service reads. All readers of a process use the same ones.
 *
 * @param nameGrowth how many times longer than its text all names together can be
 * @param smallText  a shorter text counts as one with this number of characters
 * @param warnings   the number of warnings about one text in the log
 */
// [impl->dsn~name-growth~1]
// [impl->dsn~log-warnings~1]
public record TextLimits(int nameGrowth, long smallText, int warnings) {

    private static volatile TextLimits current = new TextLimits(32, 1 << 20, 100);

    /** A service calls this one time, before it reads the first text. */
    public static void configure(TextLimits limits) {
        current = limits;
    }

    public static TextLimits current() {
        return current;
    }
}
