package io.github.arnebdt.cimnemom.version;

import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.UUID;
import java.util.regex.Pattern;

/** Selects one commit. Without values, it selects the newest commit of the branch "main". */
public record Selector(String branch, UUID commit, String tag, Instant asOf) {

    /** The start of the names of temporary branches. Only the store makes such names. */
    public static final String TEMPORARY = "temporary-";

    /** Test if the commits of the branch can disappear, because the database does not contain them. */
    public boolean isTemporary() {
        return branch != null && branch.startsWith(TEMPORARY);
    }

    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,254}");
    public static final String MAIN = "main";
    public static final Selector DEFAULT = new Selector(MAIN, null, null, null);

    /** Read the parameters of a request. Only the combination of a branch and a time is permitted. */
    public static Selector parse(String branch, String commit, String tag, String asOf) {
        int names = (branch == null ? 0 : 1) + (commit == null ? 0 : 1) + (tag == null ? 0 : 1);
        if (names > 1 || asOf != null && (commit != null || tag != null)) {
            throw new VersionException(Code.INVALID, "Use only one of branch, commit and tag. Use asOf only with a branch.");
        }
        if (commit != null) {
            return new Selector(null, parseId(commit), null, null);
        }
        if (tag != null) {
            return new Selector(null, null, tag, null);
        }
        return new Selector(branch == null ? MAIN : branch, null, null, asOf == null ? null : parseTime(asOf));
    }

    /** Test if a text can be the name of a dataset, a branch or a tag. */
    public static boolean isName(String text) {
        return text != null && NAME.matcher(text).matches() && !text.endsWith(".");
    }

    /** Test if a text has the form of a commit identifier. */
    public static boolean isId(String text) {
        return text.matches("[0-9A-Fa-f]{8}(-[0-9A-Fa-f]{4}){3}-[0-9A-Fa-f]{12}");
    }

    public static UUID parseId(String text) {
        try {
            return UUID.fromString(text);
        } catch (IllegalArgumentException e) {
            throw new VersionException(Code.INVALID, "This is not a commit ID: " + text);
        }
    }

    private static Instant parseTime(String text) {
        try {
            return DateTimeFormatter.ISO_OFFSET_DATE_TIME.parse(text, Instant::from);
        } catch (DateTimeParseException e) {
            throw new VersionException(Code.INVALID, "This is not a time with an offset, for example 2026-12-24T08:30:00Z: " + text);
        }
    }
}
