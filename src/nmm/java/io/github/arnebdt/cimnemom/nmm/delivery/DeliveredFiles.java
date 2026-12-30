package io.github.arnebdt.cimnemom.nmm.delivery;

import java.io.IOException;
import java.io.InputStream;

/** Gets the files of a request, one after the other. */
public interface DeliveredFiles {

    /** @param content the bytes of a CIMXML file. The method does not close the stream. */
    void xml(String name, InputStream content) throws IOException;

    /** The file is not a CIMXML file. */
    void ignored(String name);

    /** Nobody can open this archive in the archive. */
    void damaged(String name, String message);

    /** Sends the files of a request to a receiver. */
    interface Source {
        void send(DeliveredFiles files) throws IOException;
    }
}
