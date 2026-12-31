package io.github.arnebdt.cimnemom.text;

import java.time.Duration;

/**
 * The limits for each text that a service reads. All readers of a process use the same ones.
 *
 * @param nameGrowth  how many times longer than its text all names together can be
 * @param smallText   a shorter text counts as one with this number of characters
 * @param warnings    the number of warnings about all texts of one request in the log
 * @param valueSize   the size of one value in a file
 * @param elementSize the size of one start element in XML, with its attributes
 * @param xmlDepth    the number of XML elements in each other
 * @param xmlNames    the number of different names of XML elements and attributes in one file
 * @param readTime    the processor time to read and compare all files of one request
 * @param readSpeed   for this number of bytes, the request gets one second more
 */
// [impl->dsn~name-growth~2]
// [impl->dsn~log-warnings~2]
// [impl->dsn~file-limits~2]
public record TextLimits(int nameGrowth, long smallText, int warnings, long valueSize, long elementSize, int xmlDepth, int xmlNames, Duration readTime,
                         long readSpeed) {

    private static volatile TextLimits current = new TextLimits(32, 1 << 20, 100, 16 << 20, 64 << 10, 500, 20_000, Duration.ofSeconds(30),
            1 << 20);

    /** A service calls this one time, before it reads the first text. */
    public static void configure(TextLimits limits) {
        current = limits;
    }

    public static TextLimits current() {
        return current;
    }
}
