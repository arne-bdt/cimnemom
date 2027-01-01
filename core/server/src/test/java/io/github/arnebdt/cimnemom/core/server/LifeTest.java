package io.github.arnebdt.cimnemom.core.server;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.time.Duration;
import java.util.NoSuchElementException;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** What nobody uses ends after its life. */
class LifeTest {

    private record Nothing() {
    }

    private static boolean exists(Runnable use) {
        try {
            use.run();
            return true;
        } catch (NoSuchElementException e) {
            return false;
        }
    }

    @Test
    @Timeout(20)
    void draftsAndJobsEnd(@TempDir Path folder) throws Exception {
        try (var test = TestSystem.start(folder, Duration.ofMillis(300), Duration.ofSeconds(10), (who, right, part) -> true); var database = test.database().getConnection(); var sql = database.createStatement()) {
            var system = test.system();
            // The end of the first draft cannot delete its version. This must not stop the clock.
            test.newStudy("Ada").replace(TestSystem.PART, TestSystem.DAY, TestSystem.graph("one"));
            sql.execute("alter table store.version rename to away");
            waitUntil(() -> system.grids("Ada").drafts().isEmpty());
            sql.execute("alter table store.away rename to version");

            var draft = test.newStudy("Ada").id();
            var job = system.jobs().start("Ada", "nothing", null, work -> new Nothing()).id();
            assertThat(system.grids("Ada").drafts()).hasSize(1);
            waitUntil(() -> system.grids("Ada").drafts().isEmpty() && !exists(() -> system.jobs().status("Ada", job)));
            assertThat(exists(() -> system.grids("Ada").draft(draft))).isFalse();
        }
    }

    private static void waitUntil(BooleanSupplier isReady) throws InterruptedException {
        while (!isReady.getAsBoolean()) {
            Thread.sleep(20);
        }
    }
}
