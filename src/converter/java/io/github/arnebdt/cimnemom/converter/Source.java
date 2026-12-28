package io.github.arnebdt.cimnemom.converter;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/** The bytes of one CIMXML file. The converter reads each file more than one time. */
public interface Source {
    /** @return the name for messages and for the record */
    String name();

    InputStream open() throws IOException;

    static Source of(Path file) {
        return of(file.getFileName().toString(), () -> new BufferedInputStream(Files.newInputStream(file), 1 << 16));
    }

    static Source of(String name, byte[] content) {
        return of(name, () -> new ByteArrayInputStream(content));
    }

    static Source of(String name, Opener opener) {
        return new Source() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public InputStream open() throws IOException {
                return opener.open();
            }
        };
    }

    /** Opens the bytes from the start. */
    interface Opener {
        InputStream open() throws IOException;
    }
}
