package io.github.arnebdt.cimnemom.store;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.arnebdt.cimnemom.store.log.EventLogs;
import io.github.arnebdt.cimnemom.store.log.UnsavedContents.Limits;
import java.lang.reflect.Proxy;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

// [utest->dsn~unsaved-contents~2]
class SignsOfLifeTest {

    /** Without this, a different server deletes the unsaved work of a server with a slow cleanup, or after one error. */
    @Test
    @Timeout(30)
    void aSlowCleanupAndAnErrorDoNotStopTheSigns() throws InterruptedException {
        var signs = new CountDownLatch(5);
        var end = new CountDownLatch(1);
        var logs = (EventLogs) Proxy.newProxyInstance(EventLogs.class.getClassLoader(), new Class<?>[]{EventLogs.class}, (proxy, method, arguments) -> {
            if (method.getName().equals("cleanUnsaved")) {
                end.await();
            } else if (method.getName().equals("giveSign")) {
                signs.countDown();
                throw new IllegalStateException("The database does not answer.");
            }
            return null;
        });
        var datasets = new Datasets(logs, Clock.systemUTC(), new StoreSettings(null, null, null, Duration.ZERO, Duration.ofHours(1), "", null, TestSettings.temporaryData(), 32, null, null, null, 10_000, null, null, Duration.ZERO, null, null));
        try (var thread = new SignsOfLife(datasets, new Limits(1, Duration.ofMillis(100), Duration.ZERO))) {
            assertThat(thread).isNotNull();
            assertThat(signs.await(20, TimeUnit.SECONDS)).isTrue();
        } finally {
            end.countDown();
        }
    }

    @Test
    void theIntervalsFollowTheSettings() {
        var usual = new Limits(1, Duration.ofMinutes(5), Duration.ofMinutes(1));
        assertThat(usual.signInterval()).isEqualTo(Duration.ofSeconds(30));
        assertThat(usual.cleanupInterval()).isEqualTo(Duration.ofSeconds(30));
        // Discarded data must not stay for hours if the operator permits long pauses.
        assertThat(new Limits(1, Duration.ofDays(1), Duration.ofMinutes(1)).cleanupInterval()).isEqualTo(Duration.ofMinutes(1));
        assertThat(new Limits(1, Duration.ofDays(1), Duration.ofMillis(1)).cleanupInterval()).isEqualTo(Duration.ofSeconds(1));
    }
}
