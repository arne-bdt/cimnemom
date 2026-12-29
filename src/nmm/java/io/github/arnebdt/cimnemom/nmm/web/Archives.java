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

    /** Reads one file of an archive. The path is the name for a message, for example "north.zip/north_SSH.xml". */
    interface NamedReader {
        void read(String path, InputStream content) throws IOException;
    }

    /** The archive is empty for a file of the outer archive. Otherwise it ends with a slash. */
    private interface EntryReader {
        void read(String archive, String name, InputStream content) throws IOException;
    }

    private static final int MAX_PATH = 300;

    static boolean isArchive(String contentType) {
        return MediaType.parseMediaType(ZIP).equalsTypeAndSubtype(MediaType.parseMediaType(contentType));
    }

    /**
     * Read an archive. It can contain one archive for each document.
     *
     * @param maxBytes the limit for all files together
     */
    static void read(InputStream in, long maxBytes, Reader reader) throws IOException {
        readEntries(in, maxBytes, (archive, name, content) -> reader.read(name.toLowerCase(Locale.ROOT), content));
    }

    /** The same with the original names, and with the name of an archive in the archive. */
    static void readNamed(InputStream in, long maxBytes, NamedReader reader) throws IOException {
        readEntries(in, maxBytes, (archive, name, content) -> reader.read(archive + shortened(name), content));
    }

    /** The end of a path is the important part. */
    private static String shortened(String name) {
        return name.substring(Math.max(0, name.length() - MAX_PATH));
    }

    private static void readEntries(InputStream in, long maxBytes, EntryReader reader) throws IOException {
        try {
            read(in, "", new AtomicLong(maxBytes), reader);
        } catch (ZipException | EOFException e) {
            throw new VersionException(Code.INVALID, "This is not a complete ZIP archive: " + e.getMessage());
        }
    }

    private static void read(InputStream in, String archive, AtomicLong remaining, EntryReader reader) throws IOException {
        // The names of the entries can use an old character set. They are only for messages.
        var zip = new ZipInputStream(in, StandardCharsets.ISO_8859_1);
        var content = new LimitedInputStream(zip, remaining);
        for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
            var name = entry.getName().replaceAll("\\p{Cntrl}", "?");
            if (hasEnding(name, ".zip")) {
                if (!archive.isEmpty()) {
                    throw new VersionException(Code.INVALID, "The archive has too many levels.");
                }
                read(content, shortened(name) + "/", remaining, reader);
            } else {
                reader.read(archive, name, content);
            }
        }
    }

    static boolean hasEnding(String path, String ending) {
        return path.toLowerCase(Locale.ROOT).endsWith(ending);
    }
}
