package io.github.arnebdt.cimnemom.text;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.function.IntConsumer;

/** Tells how many bytes a reader requested, for example for a {@link NameLimit}. */
// [impl->dsn~name-growth~3]
public final class CountedInput extends FilterInputStream {

    private final IntConsumer counter;

    /** @param counter gets the number of the bytes of each step */
    public CountedInput(InputStream in, IntConsumer counter) {
        super(in);
        this.counter = counter;
    }

    @Override
    public int read() throws IOException {
        int value = super.read();
        if (value >= 0) {
            counter.accept(1);
        }
        return value;
    }

    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
        int number = super.read(buffer, offset, length);
        if (number > 0) {
            counter.accept(number);
        }
        return number;
    }
}
