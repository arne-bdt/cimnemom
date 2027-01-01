package io.github.arnebdt.cimnemom.nmm.delivery;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.regex.Pattern;

/**
 * Divides a file into blocks while a reader of its header reads it. Only one block is in the memory of this class. The stream also calculates
 * the hash of the file.
 */
// [impl->dsn~archive-upload~1]
final class BlockStream extends InputStream {

    /** Takes the blocks of a file. */
    interface Target {
        /** The method can wait until there is memory for the work on the block. */
        void write(int number, byte[] block);
    }

    private static final int START = 1 << 16;
    /** The end of a complete document. */
    private static final Pattern END = Pattern.compile("</(?:[^<>:]{1,1000}:)?RDF\\s{0,1000}>$");
    private static final int LONGEST_END = 5000;

    private final InputStream in;
    private final int tailSize;
    private final MessageDigest digest = sha256();
    private Target target;
    private byte[] block = new byte[START];
    private int used;
    private int number;
    private long size;
    private byte[] tail = new byte[0];
    private long expected = Long.MAX_VALUE;
    private IOException problem;

    /** @param tailSize the largest size of the comments after the last element */
    BlockStream(InputStream in, int tailSize) {
        this.in = in;
        this.tailSize = tailSize;
    }

    static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The next step of the reader needs a maximum of this number of bytes. Thus it cannot collect a large text. */
    void expect(int bytes) {
        expected = bytes;
    }

    /** Throw the error of the connection again, because a parser puts it into its own exception. */
    void requireConnection() throws IOException {
        if (problem != null) {
            throw problem;
        }
    }

    @Override
    public int read() throws IOException {
        var one = new byte[1];
        return read(one, 0, 1) < 0 ? -1 : one[0] & 0xff;
    }

    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
        if (expected <= 0) {
            throw new UnreadableException("The header or one text is larger than the limit (setting nmm.archive.max-header-size).");
        }
        int bytes = receive(buffer, offset, length);
        expected -= Math.max(bytes, 0);
        for (int done = 0; done < bytes; ) {
            int part = Math.min(bytes - done, room());
            System.arraycopy(buffer, offset + done, block, used, part);
            used += part;
            done += part;
        }
        return bytes;
    }

    private int receive(byte[] buffer, int offset, int length) throws IOException {
        try {
            int bytes = in.read(buffer, offset, length);
            if (bytes > 0) {
                digest.update(buffer, offset, bytes);
                size += bytes;
            }
            return bytes;
        } catch (IOException e) {
            problem = e;
            throw e;
        }
    }

    /** The free places in the block. A complete block goes to the target first. */
    private int room() {
        if (block != null && used == Contents.BLOCK) {
            hand();
        }
        if (block == null) {
            block = new byte[START];
        } else if (used == block.length) {
            block = Arrays.copyOf(block, Math.min(Contents.BLOCK, 2 * block.length));
        }
        return block.length - used;
    }

    private void hand() {
        var last = Arrays.copyOfRange(block, Math.max(0, used - tailSize), used);
        if (last.length < tailSize && tail.length > 0) {
            var both = Arrays.copyOf(tail, tail.length + last.length);
            System.arraycopy(last, 0, both, tail.length, last.length);
            last = both;
        }
        tail = last;
        target.write(number, used == block.length ? block : Arrays.copyOf(block, used));
        number++;
        used = 0;
        block = null;
    }

    /** Start to give the blocks away. Before that, the reader of the header must not read more than one block. */
    void start(Target receiver) {
        target = receiver;
    }

    /** Read the other bytes of the file, and give the last block away. */
    void finish() throws IOException {
        while (true) {
            int free = room();
            int bytes = receive(block, used, free);
            if (bytes < 0) {
                break;
            }
            used += bytes;
        }
        if (used > 0 || number == 0) {
            hand();
        }
    }

    /** Test if the document has its last element. A program that stops while it writes a file makes a file without it. */
    boolean hasEnd() {
        // A document in UTF-16 has a zero in each character of the last element.
        var text = new String(tail, StandardCharsets.ISO_8859_1).replace("\0", "");
        int end = withoutSpaces(text, text.length());
        // Comments and instructions can follow the last element.
        while (text.startsWith("-->", end - 3) || text.startsWith("?>", end - 2)) {
            // The search starts before the end. Otherwise it finds a comment again that starts there, and never stops.
            end = withoutSpaces(text, text.startsWith("-->", end - 3) ? text.lastIndexOf("<!--", end - 4) : text.lastIndexOf("<?", end - 3));
        }
        return end > 0 && END.matcher(text.substring(Math.max(0, end - LONGEST_END), end)).find();
    }

    private static int withoutSpaces(String text, int end) {
        int result = end;
        while (result > 0 && Character.isWhitespace(text.charAt(result - 1))) {
            result--;
        }
        return result;
    }

    long size() {
        return size;
    }

    /** The number of blocks that the target got. */
    int blocks() {
        return number;
    }

    byte[] hash() {
        return digest.digest();
    }
}
