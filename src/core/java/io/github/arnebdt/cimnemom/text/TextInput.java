package io.github.arnebdt.cimnemom.text;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * The text of a file, with limits for the parts that a reader keeps in memory and for the processor time. The thread that makes this object must also read
 * the text.
 *
 * <p>A reader requests more bytes only if it used all earlier ones. Thus a part is too large if the reader needs more bytes than the limit before the end of
 * the part. This is independent of the encoding.
 */
// [impl->dsn~file-limits~2]
public final class TextInput extends FilterInputStream {

    /** The input measures the time after this number of bytes or calls. */
    private static final int STEP = 4000;

    private final TextLimits limits = TextLimits.current();
    private final RequestTexts request;
    private long bytes;
    /** The number of bytes at which the present part is too large. */
    private long permitted = Long.MAX_VALUE;
    private boolean isElement;
    private long lastTime;
    private long lastBytes;
    private int calls;
    private long waited;

    public TextInput(InputStream in, RequestTexts request) {
        super(in);
        this.request = request;
        this.lastTime = time();
    }

    /** The time in which this thread works. The time in which it waits for the client does not count. */
    private long time() {
        return WorkTime.now() - (Thread.currentThread().isVirtual() ? waited : 0);
    }

    private void examine() {
        if (bytes >= permitted) {
            throw isElement ? new TextLimitException("One XML element with its attributes is larger than " + limits.elementSize() + " bytes (setting access.max-xml-element-size).")
                    : valueTooLarge(limits);
        }
        if (bytes - lastBytes >= STEP || ++calls >= STEP) {
            measure();
        }
    }

    private void measure() {
        long now = time();
        request.add(now - lastTime, bytes - lastBytes);
        lastTime = now;
        lastBytes = bytes;
        calls = 0;
    }

    static TextLimitException valueTooLarge(TextLimits limits) {
        return new TextLimitException("One value in this file is larger than " + limits.valueSize() + " bytes (setting access.max-value-size).");
    }

    /** The next part is a start element. */
    public void expectElement() {
        permitted = bytes + limits.elementSize();
        isElement = true;
    }

    /** The next part is a value, or something else that the reader does not keep. */
    public void expectValue() {
        permitted = bytes + limits.valueSize();
        isElement = false;
    }

    @Override
    public int read() throws IOException {
        examine();
        long start = System.nanoTime();
        int value = super.read();
        waited += System.nanoTime() - start;
        bytes += value < 0 ? 0 : 1;
        return value;
    }

    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
        examine();
        long start = System.nanoTime();
        int number = super.read(buffer, offset, length);
        waited += System.nanoTime() - start;
        bytes += Math.max(number, 0);
        if (number < 0) {
            measure();
        }
        return number;
    }

    /** The number of bytes that a reader requested until now. */
    public long bytes() {
        return bytes;
    }
}
