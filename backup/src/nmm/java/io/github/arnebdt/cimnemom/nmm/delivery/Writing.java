package io.github.arnebdt.cimnemom.nmm.delivery;

import java.util.List;

/** Examines if the user of a request can change data of an archive. */
// [impl->dsn~archive-permissions~1]
public interface Writing {

    /**
     * Throw an error without the permission.
     *
     * @param authority the authority, or null if the file does not tell it
     * @param profiles  the short names of all profiles of the file, or an empty list if the file tells none
     */
    void require(String authority, List<String> profiles);
}
