package io.github.arnebdt.cimnemom.version;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

// [utest->dsn~ordered-tasks~1]
@Timeout(60)
class OrderedTasksTest {

    private long free;

    @BeforeEach
    void remember() {
        free = OrderedTasks.FREE.get();
    }

    /** Each test must give all memory back, also after an error. */
    @AfterEach
    void allMemoryIsFree() throws Exception {
        for (int i = 0; i < 1000 && OrderedTasks.FREE.get() != free; i++) {
            Thread.sleep(10);
        }
        assertThat(OrderedTasks.FREE).hasValue(free);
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
        assertThat(most.get()).isLessThanOrEqualTo(OrderedTasks.MAX_OPEN);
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
