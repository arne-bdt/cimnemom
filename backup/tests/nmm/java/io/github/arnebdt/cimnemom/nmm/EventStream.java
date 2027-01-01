package io.github.arnebdt.cimnemom.nmm;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** Reads the messages of a subscription, as a browser does. */
final class EventStream implements AutoCloseable {

    /** The text that the queue contains after the end of the connection. */
    static final String CLOSED = "closed";

    private final InputStream body;
    private final AtomicInteger comments = new AtomicInteger();
    private final LinkedBlockingQueue<String> messages = new LinkedBlockingQueue<>();

    EventStream(HttpClient client, HttpRequest request) throws Exception {
        var response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        body = response.body();
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Type").orElseThrow()).startsWith("text/event-stream");
        Thread.ofVirtual().start(() -> {
            try (var lines = new BufferedReader(new InputStreamReader(body, StandardCharsets.UTF_8))) {
                var message = new StringBuilder();
                for (var line = lines.readLine(); line != null; line = lines.readLine()) {
                    if (line.startsWith(":")) {
                        comments.incrementAndGet();
                    } else if (!line.isEmpty()) {
                        message.append(line).append('\n');
                    } else if (!message.isEmpty()) {
                        messages.add(message.toString());
                        message.setLength(0);
                    }
                }
            } catch (IOException e) {
                // The test or the server closed the connection.
            }
            messages.add(CLOSED);
        });
    }

    String next() throws InterruptedException {
        var message = messages.poll(15, TimeUnit.SECONDS);
        assertThat(message).as("The message did not come.").isNotNull();
        return message;
    }

    /** The number of messages without content until now */
    int comments() {
        return comments.get();
    }

    void assertSilent() throws InterruptedException {
        assertThat(messages.poll(1, TimeUnit.SECONDS)).isNull();
    }

    @Override
    public void close() throws IOException {
        body.close();
    }
}
