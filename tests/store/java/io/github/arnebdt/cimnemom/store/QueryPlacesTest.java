package io.github.arnebdt.cimnemom.store;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.web.ServiceClient;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import org.junit.jupiter.api.Test;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.test.util.ReflectionTestUtils;

/** A store with only one place for queries, updates and validations. */
class QueryPlacesTest {

    private static final HttpClient CLIENT = new ServiceClient();

    private static HttpResponse<String> send(int port, String method, String path, String type, String body) throws Exception {
        return CLIENT.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).header("Content-Type", type)
                .method(method, HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }

    // [utest->dsn~concurrent-queries~3]
    @Test
    void anUpdateThatWaitsForItsDatasetNeedsNoPlace() throws Exception {
        try (var service = StoreApplication.application().run("--server.port=0", "--store.database.url=memory:", "--store.refresh-interval=1h", "--store.max-queries=1",
                "--store.query-timeout=2s"); var threads = Executors.newVirtualThreadPerTaskExecutor()) {
            int port = ((WebServerApplicationContext) service).getWebServer().getPort();
            for (var name : new String[] {"slow", "fast"}) {
                assertThat(send(port, "PUT", "/datasets/" + name, "text/plain", "").statusCode()).isEqualTo(201);
            }
            var store = service.getBean(Datasets.class).get("slow");
            var lock = (ReentrantLock) ReflectionTestUtils.getField(store, "lock");
            var isWriting = new CountDownLatch(1);
            var end = new CountDownLatch(1);
            var change = threads.submit(() -> store.commit(Selector.MAIN, null, new Commit.Info("Ada", ""), state -> {
                isWriting.countDown();
                try {
                    end.await();
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
                return new Changes();
            }));
            try {
                assertThat(isWriting.await(20, TimeUnit.SECONDS)).isTrue();
                var update = threads.submit(() -> send(port, "POST", "/slow/update", "application/sparql-update", "INSERT DATA { GRAPH <urn:g> { <urn:a> <urn:b> 1 } }"));
                for (int i = 0; !lock.hasQueuedThreads(); i++) {
                    assertThat(i).isLessThan(400);
                    Thread.sleep(25);
                }
                var answer = send(port, "POST", "/fast/sparql", "application/sparql-query", "ASK {}");
                assertThat(answer.statusCode()).as(answer.body()).isEqualTo(200);
                end.countDown();
                assertThat(update.get(20, TimeUnit.SECONDS).statusCode()).isEqualTo(201);
            } finally {
                end.countDown();
            }
            change.get(20, TimeUnit.SECONDS);
        }
    }
}
