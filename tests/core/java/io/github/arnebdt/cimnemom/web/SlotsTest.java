package io.github.arnebdt.cimnemom.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class SlotsTest {

    // [utest->dsn~concurrent-queries~1]
    @Test
    void onlySomeActionsRunAtTheSameTime() throws Exception {
        var slots = new Slots(3, Duration.ofMinutes(1));
        var now = new AtomicInteger();
        var most = new AtomicInteger();
        var done = new AtomicInteger();
        var threads = new ArrayList<Thread>();
        for (int i = 0; i < 40; i++) {
            threads.add(Thread.startVirtualThread(() -> {
                try {
                    slots.run("ada", () -> {
                        most.accumulateAndGet(now.incrementAndGet(), Math::max);
                        pause(5);
                        now.decrementAndGet();
                        done.incrementAndGet();
                    });
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
            }));
        }
        for (var thread : threads) {
            thread.join();
        }
        assertThat(most).hasValue(3);
        assertThat(done).hasValue(40);
        assertThat(slots.size()).isZero();
    }

    private static void pause(int milliseconds) {
        try {
            Thread.sleep(milliseconds);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    // [utest->dsn~concurrent-queries~1]
    @Test
    void anActionDoesNotWaitWithoutEnd() throws Exception {
        var slots = new Slots(1, Duration.ofMillis(20));
        var started = new CountDownLatch(1);
        var end = new CountDownLatch(1);
        var first = Thread.startVirtualThread(() -> {
            try {
                slots.run("ada", () -> {
                    started.countDown();
                    try {
                        end.await();
                    } catch (InterruptedException e) {
                        throw new IOException(e);
                    }
                });
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        });
        started.await();
        assertThatThrownBy(() -> slots.run("ada", () -> { })).isInstanceOfSatisfying(VersionException.class, e -> assertThat(e.code()).isEqualTo(Code.BUSY));
        // A different owner does not wait.
        slots.run("bob", () -> { });
        end.countDown();
        first.join();
        // An error also gives the slot back.
        for (int i = 0; i < 3; i++) {
            assertThatThrownBy(() -> slots.run("ada", () -> {
                throw new IOException("lost");
            })).hasMessage("lost");
        }
        assertThat(slots.size()).isZero();
    }

    // [utest->dsn~concurrent-queries~1]
    @Test
    void aStopOfTheServerEndsTheWait() throws Exception {
        assertThatThrownBy(() -> new Slots(0, Duration.ZERO)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("must be 1 or more");
        var slots = new Slots(1, Duration.ofMinutes(1));
        slots.run("ada", () -> {
            Thread.currentThread().interrupt();
            assertThatThrownBy(() -> slots.run("ada", () -> {
                throw new IOException("There is no free slot.");
            })).isInstanceOfSatisfying(VersionException.class, e -> assertThat(e.code()).isEqualTo(Code.BUSY));
            // The caller must see the interruption also.
            assertThat(Thread.interrupted()).isTrue();
        });
        assertThat(slots.size()).isZero();
        slots.run("ada", () -> { });
    }
}
