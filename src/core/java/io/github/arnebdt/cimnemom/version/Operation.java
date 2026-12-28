package io.github.arnebdt.cimnemom.version;

import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.util.regex.Pattern;

/**
 * The name of a change that a client wants to save only one time.
 *
 * @param attempt the number of the attempt. The server rejects the change if it knows a larger number for this name.
 */
// [impl->dsn~named-operations~1]
public record Operation(String name, int attempt) {

    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._/-]{0,199}");
    private static final Pattern HEADER = Pattern.compile("([^;]+);attempt=([0-9]{1,9})");

    public Operation {
        if (name == null || !NAME.matcher(name).matches() || attempt < 1) {
            throw new VersionException(Code.INVALID, "The name of an operation contains a maximum of 200 letters, digits and the characters '.', '_', '/' and '-'. Its attempt is 1 or more.");
        }
    }

    /** @param header the value of the header, or null */
    public static Operation parse(String header) {
        if (header == null) {
            return null;
        }
        var parts = HEADER.matcher(header.strip());
        if (!parts.matches()) {
            throw new VersionException(Code.INVALID, "The operation must have the form NAME;attempt=NUMBER.");
        }
        return new Operation(parts.group(1), Integer.parseInt(parts.group(2)));
    }

    public String header() {
        return name + ";attempt=" + attempt;
    }

    public VersionException isOld() {
        return new VersionException(Code.OLD_ATTEMPT, "The attempt " + attempt + " of the operation " + name + " cannot save its change. A newer attempt exists, or this operation has a commit.");
    }
}
