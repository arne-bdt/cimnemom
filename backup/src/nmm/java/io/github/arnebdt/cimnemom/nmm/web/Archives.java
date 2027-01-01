package io.github.arnebdt.cimnemom.nmm.web;

import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.web.LimitedInputStream;
import io.github.arnebdt.cimnemom.web.SizeLimit;
import java.io.EOFException;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.zip.ZipException;
import java.util.zip.ZipInputStream;
import org.springframework.http.MediaType;

/** Reads the files of a request: one file, or a ZIP archive with files. */
final class Archives {

    static final String ZIP = "application/zip";

    private Archives() {
    }

    /** The limits for one archive, together with the archives in it. An object is for only one request. */
    // [impl->dsn~import-files~1]
    static final class Limits {
        private final SizeLimit size;
        private final int maximum;
        private final String setting;
        private int entries;

        /**
         * @param size    the limit for the bytes of all files, also of the files that nobody uses
         * @param maximum the number of files and folders
         * @param setting the name of the setting with this number
         */
        Limits(SizeLimit size, int maximum, String setting) {
            this.size = size;
            this.maximum = maximum;
            this.setting = setting;
        }

        private void count() {
            if (++entries > maximum) {
                throw new VersionException(Code.TOO_LARGE, "The archive contains more than " + maximum + " files and folders (setting " + setting + ").");
            }
        }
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

    /** Reads an archive that must be complete. A damaged archive in the archive does not stop the others. */
    interface CompleteReader extends NamedReader {
        void damaged(String archive, String message);
    }

    /** The end of a ZIP archive: its table has a last entry with this signature, a fixed size, and a comment. */
    private static final int END_SIGNATURE = 0x06054b50;
    private static final int END_SIZE = 22;
    /** For more than 65535 entries, or for large archives, the number is in a second record. A third one before the end tells its position. */
    private static final int LARGE_END_SIGNATURE = 0x06064b50;
    private static final int LOCATOR_SIGNATURE = 0x07064b50;
    private static final int LARGE_END_SIZE = 56;
    private static final int LOCATOR_SIZE = 20;
    private static final int MANY_ENTRIES = 0xffff;
    private static final int MAX_PATH = 300;

    static boolean isArchive(String contentType) {
        return MediaType.parseMediaType(ZIP).equalsTypeAndSubtype(MediaType.parseMediaType(contentType));
    }

    /**
     * Read an archive. It can contain one archive for each document.
     */
    static void read(InputStream in, Limits limits, Reader reader) throws IOException {
        readEntries(in, limits, (archive, name, content) -> reader.read(name.toLowerCase(Locale.ROOT), content));
    }

    /** The same with the original names, and with the name of an archive in the archive. */
    static void readNamed(InputStream in, Limits limits, NamedReader reader) throws IOException {
        readEntries(in, limits, (archive, name, content) -> reader.read(archive + shortened(name), content));
    }

    /** The same, but a damaged archive in the archive does not stop the others. */
    // [impl->dsn~archive-upload~1]
    static void readComplete(InputStream in, Limits limits, CompleteReader reader) throws IOException {
        try {
            var tail = new TailStream(in);
            long entries = read(tail, "", limits, (archive, name, content) -> {
                var path = archive + shortened(name);
                if (!hasEnding(name, ".zip")) {
                    reader.read(path, content);
                    return;
                }
                var part = new TailStream(content);
                try {
                    long files = read(part, path + "/", limits, (inner, entry, file) -> {
                        if (hasEnding(entry, ".zip")) {
                            throw new ZipException("The archive has too many levels.");
                        }
                        reader.read(inner + shortened(entry), file);
                    });
                    part.requireEnd(files);
                } catch (ZipException | EOFException e) {
                    if (part.isFailed()) {
                        throw e;
                    }
                    reader.damaged(path, "This is not a complete ZIP archive: " + e.getMessage());
                }
            });
            tail.requireEnd(entries);
        } catch (ZipException | EOFException e) {
            throw new VersionException(Code.INVALID, "This is not a complete ZIP archive: " + e.getMessage());
        }
    }

    /** The limit must also count the bytes that nobody reads. */
    private static void drain(InputStream in) throws IOException {
        in.transferTo(OutputStream.nullOutputStream());
    }

    /** Keeps the last bytes of an archive. */
    private static final class TailStream extends FilterInputStream {
        private final byte[] last = new byte[1 << 17];
        private long size;
        private boolean isFailed;

        TailStream(InputStream in) {
            super(in);
        }

        /** The problem is in the outer archive or in the connection. */
        boolean isFailed() {
            return isFailed;
        }

        @Override
        public int read() throws IOException {
            var one = new byte[1];
            return read(one, 0, 1) < 0 ? -1 : one[0] & 0xff;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            int bytes;
            try {
                bytes = in.read(buffer, offset, length);
            } catch (IOException e) {
                isFailed = true;
                throw e;
            }
            for (int done = Math.max(0, bytes - last.length); done < bytes; ) {
                int position = (int) ((size + done) % last.length);
                int part = Math.min(bytes - done, last.length - position);
                System.arraycopy(buffer, offset + done, last, position, part);
                done += part;
            }
            size += Math.max(bytes, 0);
            return bytes;
        }

        private int at(long position) {
            return last[(int) (position % last.length)] & 0xff;
        }

        /** A number with its lowest byte first */
        private long number(long position, int bytes) {
            long result = 0;
            for (int i = bytes - 1; i >= 0; i--) {
                result = result << 8 | at(position + i);
            }
            return result;
        }

        /**
         * The table at the end must be there, and it must have the same number of entries. Without the table, an archive that a stopped program or a
         * lost connection cut between two files looks complete. If the start of one entry is damaged, the reader does not find the ones after it.
         */
        void requireEnd(long entries) throws IOException {
            drain(this);
            long first = Math.max(0, size - last.length);
            // Some programs fill the last block of the archive with zeros, or add a new line.
            long filled = size;
            while (filled > first && (at(filled - 1) == 0 || Character.isWhitespace(at(filled - 1)))) {
                filled--;
            }
            for (long start = size - END_SIZE; start >= first; start--) {
                long end = number(start, 4) == END_SIGNATURE ? start + END_SIZE + number(start + 20, 2) : 0;
                if (end >= filled && end <= size) {
                    requireEntries(entries, start);
                    return;
                }
            }
            throw new EOFException("The end of the archive is missing.");
        }

        private void requireEntries(long entries, long end) throws IOException {
            long expected = number(end + 10, 2);
            long large = end - LOCATOR_SIZE - LARGE_END_SIZE;
            boolean isLarge = expected == MANY_ENTRIES && large >= Math.max(0, size - last.length) && number(end - LOCATOR_SIZE, 4) == LOCATOR_SIGNATURE
                    && number(large, 4) == LARGE_END_SIGNATURE;
            // Without the second record, some programs only write the lowest two bytes of a large number.
            if (isLarge ? entries != number(large + 32, 8) : (entries & MANY_ENTRIES) != expected) {
                throw new EOFException("The table of the archive contains a different number of files than the archive (" + entries + ").");
            }
        }

        @Override
        public void close() {
            // The caller closes the stream.
        }
    }

    /** The end of a path is the important part. */
    private static String shortened(String name) {
        return name.substring(Math.max(0, name.length() - MAX_PATH));
    }

    private static void readEntries(InputStream in, Limits limits, EntryReader reader) throws IOException {
        try {
            var tail = new TailStream(in);
            long entries = read(tail, "", limits, (archive, name, content) -> {
                if (!hasEnding(name, ".zip")) {
                    reader.read(archive, name, content);
                    return;
                }
                var part = new TailStream(content);
                long files = read(part, shortened(name) + "/", limits, (inner, entry, file) -> {
                    if (hasEnding(entry, ".zip")) {
                        throw new VersionException(Code.INVALID, "The archive has too many levels.");
                    }
                    reader.read(inner, entry, file);
                });
                part.requireEnd(files);
            });
            tail.requireEnd(entries);
        } catch (ZipException | EOFException e) {
            throw new VersionException(Code.INVALID, "This is not a complete ZIP archive: " + e.getMessage());
        }
    }

    /** @return the number of entries */
    private static long read(InputStream in, String archive, Limits limits, EntryReader reader) throws IOException {
        // The names of the entries can use an old character set. They are only for messages.
        var zip = new ZipInputStream(in, StandardCharsets.ISO_8859_1);
        var content = new LimitedInputStream(zip, limits.size);
        long entries = 0;
        for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
            limits.count();
            var name = entry.getName().replaceAll("\\p{Cntrl}", "?");
            reader.read(archive, name, content);
            drain(content);
            entries++;
        }
        return entries;
    }

    static boolean hasEnding(String path, String ending) {
        return path.toLowerCase(Locale.ROOT).endsWith(ending);
    }
}
