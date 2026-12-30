package io.github.arnebdt.cimnemom.nmm.delivery;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * What the archive did with one file of a request.
 *
 * @param model      the number of the file in the archive, or null
 * @param identifier the identifier of the model, or null
 * @param message    the problem, or null
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record FileResult(String file, Result result, Long model, String identifier, String authority, String profile, String message) {

    /** The result for one file. */
    public enum Result {
        NEW,
        /** The archive had the same file before. */
        KNOWN,
        /** The archive had this identifier with other bytes before. It keeps the two files. */
        CONFLICT,
        /** Nobody can read the header, or the end of the document is missing. The archive keeps the bytes. */
        UNREADABLE,
        /** An archive in the archive is damaged. The archive has no bytes of the file. */
        DAMAGED,
        /** The file is not a CIMXML file. The archive has no bytes of it. */
        IGNORED
    }
}
