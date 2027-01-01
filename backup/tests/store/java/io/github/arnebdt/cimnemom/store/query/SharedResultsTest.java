package io.github.arnebdt.cimnemom.store.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.jena.graph.Graph;
import org.apache.jena.query.QueryCancelledException;
import org.apache.jena.riot.resultset.ResultSetLang;
import org.apache.jena.sparql.core.DatasetGraphFactory;
import org.apache.jena.sparql.sse.SSE;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

// [utest->dsn~shared-results~1]
class SharedResultsTest {

    private static final Duration LONG = Duration.ofSeconds(20);

    private final AtomicInteger shared = new AtomicInteger();
    private final AtomicInteger calculations = new AtomicInteger();
    private final SharedResults results = new SharedResults(shared::incrementAndGet);
    private final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor();
    private final CountDownLatch started = new CountDownLatch(1);
    private final CountDownLatch finish = new CountDownLatch(1);

    @AfterEach
    void stop() {
        finish.countDown();
        threads.close();
    }

    private Future<byte[]> request(Object key, SharedResults.Calculation calculation) {
        return threads.submit(() -> {
            var out = new ByteArrayOutputStream();
            results.write(key, LONG, out, calculation);
            return out.toByteArray();
        });
    }

    /** Writes some bytes after the test permits it. */
    private SharedResults.Calculation slow(int size) {
        return out -> {
            calculations.incrementAndGet();
            started.countDown();
            await(finish);
            for (int i = 0; i < size; i += 1000) {
                out.write(new byte[Math.min(1000, size - i)]);
            }
        };
    }

    private static void await(CountDownLatch latch) throws IOException {
        try {
            assertThat(latch.await(20, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
            throw new IOException(e);
        }
    }

    /** Start one calculation, and then more requests that wait for it. */
    private List<Future<byte[]>> together(int size) throws Exception {
        var all = new ArrayList<>(List.of(request("a", slow(size))));
        await(started);
        for (int i = 0; i < 20; i++) {
            all.add(request("a", slow(size)));
        }
        // The virtual threads need some time until they wait.
        Thread.sleep(300);
        return all;
    }

    @Test
    void identicalRequestsGetOneResult() throws Exception {
        for (int size : new int[] {0, 2500, SharedResults.ALONE + 5000}) {
            if (size == 0) {
                var all = together(size);
                finish.countDown();
                for (var one : all) {
                    assertThat(one.get()).hasSize(size);
                }
                assertThat(calculations).hasValue(1);
                assertThat(shared).hasValue(20);
            } else {
                assertThat(request("a", slow(size)).get()).hasSize(size);
            }
        }
        // A later request calculates again.
        assertThat(calculations).hasValue(3);
    }

    @Test
    void aMediumResultIsSharedOnlyIfSomebodyWaits() throws Exception {
        var all = together(SharedResults.ALONE + 5000);
        finish.countDown();
        for (var one : all) {
            assertThat(one.get()).hasSize(SharedResults.ALONE + 5000);
        }
        assertThat(calculations).hasValue(1);
    }

    @Test
    void aVeryLargeResultIsNotShared() throws Exception {
        var all = together(SharedResults.LARGEST + 5000);
        finish.countDown();
        for (var one : all) {
            assertThat(one.get().length).isEqualTo(SharedResults.LARGEST + 5000);
        }
        assertThat(calculations).hasValue(21);
        assertThat(shared).hasValue(0);
    }

    @Test
    void differentRequestsAndRequestsWithoutAKeyAreSeparate() throws Exception {
        var all = List.of(request("a", slow(1)), request("b", slow(1)), request(null, slow(1)), request(null, slow(1)));
        finish.countDown();
        for (var one : all) {
            assertThat(one.get()).hasSize(1);
        }
        assertThat(calculations).hasValue(4);
    }

    @Test
    void allRequestsGetTheError() throws Exception {
        SharedResults.Calculation failure = out -> {
            calculations.incrementAndGet();
            started.countDown();
            await(finish);
            throw new QueryCancelledException();
        };
        var first = request("a", failure);
        await(started);
        var second = request("a", failure);
        Thread.sleep(200);
        finish.countDown();
        for (var one : List.of(first, second)) {
            assertThatThrownBy(one::get).isInstanceOf(ExecutionException.class).hasCauseInstanceOf(QueryCancelledException.class);
        }
        assertThat(calculations).hasValue(1);
        assertThat(request("a", slow(3)).get()).hasSize(3);
    }

    @Test
    void aClientThatStopsHasNoEffectOnTheOthers() throws Exception {
        var broken = threads.submit(() -> {
            results.write("a", LONG, new OutputStream() {
                @Override
                public void write(int b) throws IOException {
                    throw new IOException("The client is not there.");
                }
            }, slow(10));
            return null;
        });
        await(started);
        var second = request("a", slow(10));
        Thread.sleep(200);
        finish.countDown();
        assertThat(second.get()).hasSize(10);
        assertThatThrownBy(broken::get).hasCauseInstanceOf(IOException.class);
        assertThat(calculations).hasValue(1);
    }

    @Test
    void aRequestDoesNotWaitLongerThanItsLimit() throws Exception {
        request("a", slow(1));
        await(started);
        assertThatThrownBy(() -> results.write("a", Duration.ofMillis(50), new ByteArrayOutputStream(), slow(1))).isInstanceOf(QueryCancelledException.class);
    }

    // [utest->dsn~query-cache~1]
    @Test
    void manyThreadsCanUseOneParsedQuery() throws Exception {
        Graph graph = SSE.parseGraph("(graph (<urn:a> <urn:p> 1) (<urn:b> <urn:p> 2) (<urn:c> <urn:p> 3) (<urn:a> <urn:q> <urn:b>) (<urn:b> <urn:q> <urn:c>))");
        var data = DatasetGraphFactory.wrap(graph);
        var texts = List.of(
                "SELECT ?s { VALUES ?v { } ?s <urn:p> ?v FILTER NOT EXISTS { ?s <urn:q> $no } }",
                "SELECT ?s { ?s <urn:p> ?v FILTER (<http://www.w3.org/2001/XMLSchema#integer>(STR(?v)) = $v) }",
                "SELECT ?s { ?s <urn:p> ?v { SELECT ?v (COUNT(*) AS ?n) { ?x <urn:p> ?v } GROUP BY ?v HAVING (COUNT(*) = 1) } FILTER REGEX(STR(?v), $text) }",
                "SELECT ?s { ?s <urn:q>* <urn:c> . ?s <urn:p> $v }");
        var all = new ArrayList<Future<?>>();
        for (int i = 0; i < 4000; i++) {
            int value = i % 3 + 1;
            var text = texts.get(i % texts.size());
            all.add(threads.submit(() -> {
                var parameters = new java.util.LinkedHashMap<String, String[]>();
                parameters.put(text.contains("$text") ? "$text" : "$v", new String[] {text.contains("$text") ? "\"" + value + "\"" : "" + value});
                if (text.contains("$no")) {
                    parameters.put("$no", new String[] {"<urn:none>"});
                }
                var out = new ByteArrayOutputStream();
                // A graph in one request must not change the query of the others.
                var query = new SparqlQuery(text, "http://example.org/", value == 2 ? List.of("urn:x-arq:DefaultGraph") : List.of(), List.of(), Parameters.of(parameters));
                query.execute(data, ResultSetLang.RS_CSV, LONG, out);
                assertThat(out.toString()).as(text + value).isEqualTo("s\r\nurn:" + "abc".charAt(value - 1) + "\r\n");
                return null;
            }));
        }
        for (var one : all) {
            one.get();
        }
    }

    @Test
    void aQueryWithRandomValuesIsNotRepeatable() {
        for (var text : List.of("SELECT (UUID() AS ?u) {}", "SELECT * { FILTER (rand () > 0.5) }", "SELECT (NOW() AS ?n) {}", "SELECT (STRUUID() AS ?u) {}",
                "PREFIX f: <http://jena.apache.org/ARQ/function#> SELECT (f:now() AS ?n) {}")) {
            assertThat(new SparqlQuery(text, "http://example.org/", List.of(), List.of(), Parameters.NONE).isRepeatable()).as(text).isFalse();
        }
        assertThat(new SparqlQuery("SELECT (COUNT(*) AS ?uuid) { ?s ?p ?now }", "http://example.org/", List.of(), List.of(), Parameters.NONE).isRepeatable()).isTrue();
    }

    /** For example, the server has no memory for the result. */
    @Test
    void aSeriousErrorDoesNotLeaveTheOthersWaiting() throws Exception {
        SharedResults.Calculation failure = out -> {
            calculations.incrementAndGet();
            started.countDown();
            await(finish);
            throw new OutOfMemoryError("test");
        };
        var first = request("a", failure);
        await(started);
        var second = request("a", failure);
        Thread.sleep(200);
        finish.countDown();
        assertThatThrownBy(() -> first.get(5, TimeUnit.SECONDS)).hasCauseInstanceOf(OutOfMemoryError.class);
        assertThatThrownBy(() -> second.get(5, TimeUnit.SECONDS)).hasRootCauseInstanceOf(OutOfMemoryError.class);
        assertThat(calculations).hasValue(1);
        assertThat(request("a", out -> out.write('x')).get()).containsExactly('x');
    }

    @Test
    void aStopOfTheServerEndsTheWait() throws Exception {
        request("a", slow(1));
        await(started);
        Thread.currentThread().interrupt();
        try {
            assertThatThrownBy(() -> results.write("a", LONG, new ByteArrayOutputStream(), slow(1))).isInstanceOf(QueryCancelledException.class);
        } finally {
            assertThat(Thread.interrupted()).isTrue();
        }
    }
}
