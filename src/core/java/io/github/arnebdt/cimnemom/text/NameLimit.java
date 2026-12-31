package io.github.arnebdt.cimnemom.text;

import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.util.function.LongSupplier;

/**
 * Counts the characters of the names in one text. A prefix or a base makes each name longer than its form in the text. The memory for the names must stay in
 * a relation to the size of the text.
 */
// [impl->dsn~name-growth~2]
public final class NameLimit {

    /** For each base, a reader makes a table for the names that it already completed. This table needs approximately the same memory as this number of characters. */
    private static final int TABLE = 1 << 16;

    private final LongSupplier size;
    private final TextLimits limits = TextLimits.current();
    private long names;
    /** Below this number of characters, no examination of the size is necessary. */
    private long permitted = limits.nameGrowth() * limits.smallText();

    /** @param size the number of characters or bytes of the text that the server read until now */
    public NameLimit(LongSupplier size) {
        this.size = size;
    }

    /** @param characters the length of a new name */
    public void add(long characters) {
        names += characters;
        if (names > permitted) {
            permitted = Math.multiplyExact(limits.nameGrowth(), Math.max(limits.smallText(), size.getAsLong()));
            if (names > permitted) {
                throw new VersionException(Code.INVALID, "The names in this text are more than " + limits.nameGrowth() + " times longer than the text itself, because a prefix or "
                        + "a base is very long, or because there are too many bases. Use a shorter one. The operator can change this limit (access.max-name-growth).");
            }
        }
    }

    /** Count a base that the text did not use before. */
    public void addBase() {
        add(TABLE);
    }
}
