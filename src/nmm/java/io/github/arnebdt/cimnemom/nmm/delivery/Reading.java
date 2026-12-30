package io.github.arnebdt.cimnemom.nmm.delivery;

import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.util.List;

/** What the user of a request can read in an archive. */
// [impl->dsn~archive-permissions~1]
public interface Reading {

    /** This character is not possible in a name. */
    String UNKNOWN = "?";

    /**
     * @param authority the authority, or null if the file does not tell it
     * @param profiles  the short names of all profiles of the file. The user needs a permission for each one. The list is empty if the file tells none.
     */
    boolean canRead(String authority, List<String> profiles);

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

    /** The names of the data of one file in the permissions. */
    static List<String> graphs(String authority, List<String> profiles) {
        return profiles.isEmpty() ? List.of(graph(authority, null)) : profiles.stream().map(profile -> graph(authority, profile)).distinct().toList();
    }

    /** The user can also read files whose header nobody can read. */
    default boolean canReadAll() {
        return canRead(null, List.of());
    }
}
