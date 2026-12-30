package io.github.arnebdt.cimnemom.nmm.delivery;

import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.version.VersionException;

/** What the user of a request can read in an archive. */
// [impl->dsn~archive-permissions~1]
public interface Reading {

    /** This character is not possible in a name. */
    String UNKNOWN = "?";

    /**
     * @param authority the authority, or null if the file does not tell it
     * @param profile   the short name of the profile, or null if the file does not tell it
     */
    boolean canRead(String authority, String profile);

    /** The login name of the user, or null without a login. A user can see the own runs. */
    String user();

    /** The name of the data in the permissions. It has the same form as in a dataset. No permission for one authority or one profile agrees with an unknown value. */
    static String graph(String authority, String profile) {
        String owner;
        try {
            owner = authority == null ? UNKNOWN : Part.owner(authority);
        } catch (VersionException e) {
            // The text of the header has no useful character.
            owner = UNKNOWN;
        }
        return "cgmes:model:" + (profile == null ? UNKNOWN : ProfileNames.forPermission(profile)) + ":" + owner;
    }

    /** The user can also read files whose header nobody can read. */
    default boolean canReadAll() {
        return canRead(null, null);
    }
}
