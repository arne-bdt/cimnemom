package io.github.arnebdt.cimnemom.core.store;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;

/** A connection to the database that can break after the database accepted a transaction, but before the client gets the answer. */
final class CutConnection implements AutoCloseable {

    private final ServerSocket entrance = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
    private final AtomicBoolean isCut = new AtomicBoolean();

    CutConnection(String host, int port) throws IOException {
        Thread.ofVirtual().start(() -> {
            while (!entrance.isClosed()) {
                try {
                    var client = entrance.accept();
                    var database = new Socket(host, port);
                    Thread.ofVirtual().start(() -> copy(client, database, false));
                    Thread.ofVirtual().start(() -> copy(database, client, true));
                } catch (IOException e) {
                    // The test closed the entrance.
                }
            }
        });
    }

    int port() {
        return entrance.getLocalPort();
    }

    void loseNextCommit() {
        isCut.set(true);
    }

    boolean didLoseCommit() {
        return !isCut.get();
    }

    private void copy(Socket from, Socket to, boolean isAnswer) {
        try (from; to) {
            var bytes = new byte[1 << 16];
            for (int size = from.getInputStream().read(bytes); size > 0; size = from.getInputStream().read(bytes)) {
                if (isAnswer && new String(bytes, 0, size, StandardCharsets.ISO_8859_1).contains("COMMIT\0") && isCut.compareAndSet(true, false)) {
                    return;
                }
                to.getOutputStream().write(bytes, 0, size);
            }
        } catch (IOException e) {
            // One side closed the connection.
        }
    }

    @Override
    public void close() throws IOException {
        entrance.close();
    }
}
