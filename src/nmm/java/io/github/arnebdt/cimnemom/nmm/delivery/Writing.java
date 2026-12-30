package io.github.arnebdt.cimnemom.nmm.delivery;

/** Examines if the user of a request can change data of an archive. */
// [impl->dsn~archive-permissions~1]
public interface Writing {

    /**
     * Throw an error without the permission.
     *
     * @param authority the authority, or null if the file does not tell it
     * @param profile   the short name of the profile, or null if the file does not tell it
     */
    void require(String authority, String profile);
}
