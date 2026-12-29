package io.github.arnebdt.cimnemom.version;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.arnebdt.cimnemom.settings.WorkSettings;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.Parameter;
import org.junit.jupiter.params.ParameterizedClass;
import org.junit.jupiter.params.provider.ValueSource;

// [utest->dsn~ordered-tasks~2]
// The method join() does not stop after an interrupt. Thus the test needs its own thread.
@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
@ParameterizedClass(name = "{0} threads")
@ValueSource(ints = {1, 2, 8, 64})
class OrderedTasksTest {

    @Parameter
    private int threads;
    private long free;

    @AfterAll
    static void useDefaults() {
        GraphTasks.configure(WorkSettings.defaults());
    }

    @BeforeEach
    void remember() {
        GraphTasks.configure(new WorkSettings(threads, null, null, null, null, null));
        free = GraphTasks.group().free.get();
    }

    /** Each test must give all memory back, also after an error. */
    @AfterEach
    void allMemoryIsFree() throws Exception {
        for (int i = 0; i < 1000 && GraphTasks.group().free.get() != free; i++) {
            Thread.sleep(10);
        }
        assertThat(GraphTasks.group().free).hasValue(free);
    }

    @Test
    void theReceiverGetsAllPartsInTheirSequence() throws Exception {
        var result = new ArrayList<Integer>();
        var caller = Thread.currentThread();
        try (var tasks = new OrderedTasks<Integer>(part -> 1, part -> {
            assertThat(Thread.currentThread()).isSameAs(caller);
            result.add(part);
        })) {
            for (int i = 0; i < 500; i++) {
                int number = i;
                tasks.add(1, stop -> {
                    LockSupport.parkNanos(ThreadLocalRandom.current().nextLong(500_000));
                    return number;
                });
            }
            tasks.finish();
        }
        assertThat(result).isEqualTo(IntStream.range(0, 500).boxed().toList());
    }

    @Test
    void aSlowReceiverLimitsTheOpenParts() throws Exception {
        var made = new AtomicInteger();
        var used = new AtomicInteger();
        var most = new AtomicInteger();
        try (var tasks = new OrderedTasks<Integer>(part -> 1, part -> {
            Thread.yield();
            most.accumulateAndGet(made.get() - used.getAndIncrement(), Math::max);
        })) {
            for (int i = 0; i < 1000; i++) {
                tasks.add(1, stop -> made.incrementAndGet());
            }
            tasks.finish();
        }
        assertThat(used).hasValue(1000);
        assertThat(most.get()).isLessThanOrEqualTo(GraphTasks.settings().tuning().openParts());
    }

    @Test
    void withoutFreeMemoryOnePartIsOpen() throws Exception {
        var open = new AtomicInteger();
        var used = new AtomicInteger();
        try (var tasks = new OrderedTasks<Integer>(part -> 0, part -> {
            open.decrementAndGet();
            used.incrementAndGet();
        })) {
            for (int i = 0; i < 20; i++) {
                tasks.add(Long.MAX_VALUE / 4, stop -> {
                    assertThat(open.incrementAndGet()).isEqualTo(1);
                    return 1;
                });
            }
            tasks.finish();
        }
        assertThat(used).hasValue(20);
    }

    private static void pause(long milliseconds) {
        LockSupport.parkNanos(milliseconds * 1_000_000);
    }

    /** Counts the threads that do something at the same time. */
    private static final class Meter {
        private final AtomicInteger now = new AtomicInteger();
        private final AtomicInteger most = new AtomicInteger();

        void during(Runnable work) {
            most.accumulateAndGet(now.incrementAndGet(), Math::max);
            work.run();
            now.decrementAndGet();
        }
    }

    /** Ten results wait for a slow store. When its answers arrive, not more than the common threads can calculate. */
    @Test
    void allResultsTogetherHaveOneLimitForWorkAndForRequests() throws Exception {
        var requests = new Meter();
        var work = new Meter();
        var received = new AtomicInteger();
        var results = IntStream.range(0, 10).mapToObj(i -> CompletableFuture.runAsync(() -> {
            try (var tasks = new OrderedTasks<Integer>(part -> 1, part -> received.incrementAndGet())) {
                for (int k = 0; k < 16; k++) {
                    int number = k;
                    tasks.add(1, () -> {
                        requests.during(() -> pause(30));
                        return number;
                    }, (data, stop) -> {
                        work.during(() -> pause(10));
                        return data;
                    });
                }
                tasks.finish();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }, task -> Thread.ofVirtual().start(task))).toList();
        results.forEach(CompletableFuture::join);
        assertThat(received).hasValue(160);
        assertThat(requests.most.get()).isLessThanOrEqualTo(GraphTasks.settings().requests());
        assertThat(work.most.get()).isLessThanOrEqualTo(GraphTasks.settings().parts());
    }

    /** A slow answer of a different process must not stop the work of others. */
    @Test
    void otherTasksContinueWhileAllRequestsWait() throws Exception {
        var answer = new CompletableFuture<Integer>();
        var result = new ArrayList<Integer>();
        try (var tasks = new OrderedTasks<Integer>(part -> 1, result::add)) {
            // With one more part, the method waits for the first one. The settings contain the maximum.
            for (int i = 0; i < GraphTasks.settings().tuning().openParts(); i++) {
                tasks.add(1, answer::join, (data, stop) -> data);
            }
            GraphTasks.forEach(IntStream.range(0, 50).boxed().toList(), item -> { });
            assertThat(result).isEmpty();
            answer.complete(7);
            tasks.finish();
        }
        assertThat(result).hasSize(GraphTasks.settings().tuning().openParts()).containsOnly(7);
    }

    /** For example, a user saves a large change during several exports. */
    @Test
    void oneThreadStaysFreeForOtherWork() throws Exception {
        assumeTrue(threads > 1);
        var end = new CompletableFuture<Integer>();
        var started = new AtomicInteger();
        try (var tasks = new OrderedTasks<Integer>(part -> 1, part -> { })) {
            for (int i = 0; i < GraphTasks.settings().tuning().openParts(); i++) {
                tasks.add(1, stop -> {
                    started.incrementAndGet();
                    return end.join();
                });
            }
            for (int i = 0; i < 1000 && started.get() < GraphTasks.settings().parts(); i++) {
                pause(10);
            }
            var done = new AtomicInteger();
            GraphTasks.forEach(IntStream.range(0, 50).boxed().toList(), item -> done.incrementAndGet());
            assertThat(done).hasValue(50);
            assertThat(started).hasValue(GraphTasks.settings().parts());
            end.complete(1);
            tasks.finish();
        }
        assertThat(started).hasValue(GraphTasks.settings().tuning().openParts());
    }

    @Test
    void anErrorOfARequestIsTheErrorOfItsPart() {
        var error = new VersionException(Code.INVALID, "store");
        assertThatThrownBy(() -> {
            try (var tasks = new OrderedTasks<Integer>(part -> 1, part -> { })) {
                tasks.add(1, () -> {
                    throw error;
                }, (data, stop) -> 1);
                tasks.finish();
            }
        }).isSameAs(error);
    }

    /** After an error, the requests that did not start must not go to the store. */
    @Test
    void anEndedResultSendsNoMoreRequests() throws Exception {
        var answer = new CompletableFuture<Integer>();
        var requests = new AtomicInteger();
        try (var tasks = new OrderedTasks<Integer>(part -> 1, part -> { })) {
            for (int i = 0; i < GraphTasks.settings().tuning().openParts(); i++) {
                tasks.add(1, () -> {
                    requests.incrementAndGet();
                    return answer.join();
                }, (data, stop) -> data);
            }
            for (int i = 0; i < 1000 && requests.get() < GraphTasks.settings().requests(); i++) {
                pause(10);
            }
        }
        answer.complete(7);
        allMemoryIsFree();
        assertThat(requests).hasValue(GraphTasks.settings().requests());
    }

    @Test
    void theFirstErrorInTheSequenceCounts() {
        var error = new VersionException(Code.INVALID, "first");
        var result = new ArrayList<Integer>();
        assertThatThrownBy(() -> {
            try (var tasks = new OrderedTasks<Integer>(part -> 1, result::add)) {
                tasks.add(1, stop -> 1);
                tasks.add(1, stop -> {
                    LockSupport.parkNanos(20_000_000);
                    throw error;
                });
                tasks.add(1, stop -> {
                    throw new IllegalStateException("second");
                });
                tasks.finish();
            }
        }).isSameAs(error);
        assertThat(result).isEqualTo(List.of(1));
    }

    @Test
    void theWorkStopsWhenTheClientIsAway() throws Exception {
        var error = new IOException("The client is away.");
        var hasStopped = new CountDownLatch(1);
        assertThatThrownBy(() -> {
            try (var tasks = new OrderedTasks<Integer>(part -> 1, part -> {
                LockSupport.parkNanos(20_000_000);
                throw error;
            })) {
                tasks.add(1, stop -> {
                    LockSupport.parkNanos(20_000_000);
                    return 1;
                });
                tasks.add(1, stop -> {
                    try {
                        while (true) {
                            stop.run();
                            Thread.onSpinWait();
                        }
                    } finally {
                        hasStopped.countDown();
                    }
                });
                tasks.finish();
            }
        }).isSameAs(error);
        assertThat(hasStopped.await(20, TimeUnit.SECONDS)).isTrue();
    }
}
