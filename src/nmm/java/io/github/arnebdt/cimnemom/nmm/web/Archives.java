package io.github.arnebdt.cimnemom.nmm.web;

import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.web.LimitedInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.ZipException;
import java.util.zip.ZipInputStream;
import org.springframework.http.MediaType;

/** Reads the files of a request: one file, or a ZIP archive with files. */
final class Archives {

    static final String ZIP = "application/zip";

    private Archives() {
    }

    /** Reads one file of an archive. The name has only lower-case letters. */
    interface Reader {
        void read(String name, InputStream content) throws IOException;
    }

    static boolean isArchive(String contentType) {
        return MediaType.parseMediaType(ZIP).equalsTypeAndSubtype(MediaType.parseMediaType(contentType));
    }

    /**
     * Read an archive. It can contain one archive for each document.
     *
     * @param maxBytes the limit for all files together
     */
    static void read(InputStream in, long maxBytes, Reader reader) throws IOException {
        try {
            read(in, 0, new AtomicLong(maxBytes), reader);
        } catch (ZipException | EOFException e) {
            throw new VersionException(Code.INVALID, "This is not a complete ZIP archive: " + e.getMessage());
        }
    }

    private static void read(InputStream in, int depth, AtomicLong remaining, Reader reader) throws IOException {
        // The names of the entries can use an old character set. They are not important here.
        var zip = new ZipInputStream(in, StandardCharsets.ISO_8859_1);
        var content = new LimitedInputStream(zip, remaining);
        for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
            var name = entry.getName().toLowerCase(Locale.ROOT);
            if (name.endsWith(".zip")) {
                if (depth > 0) {
                    throw new VersionException(Code.INVALID, "The archive has too many levels.");
                }
                read(content, depth + 1, remaining, reader);
            } else {
                reader.read(name, content);
            }
        }
    }
}
