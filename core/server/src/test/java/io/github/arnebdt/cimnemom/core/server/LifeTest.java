package io.github.arnebdt.cimnemom.core.server;

import static org.assertj.core.api.Assertions.assertThat;

import com.zaxxer.hikari.HikariDataSource;
import io.github.arnebdt.cimnemom.core.api.NewStudy;
import io.github.arnebdt.cimnemom.core.api.Period;
import io.github.arnebdt.cimnemom.core.grid.GridSystem;
import io.github.arnebdt.cimnemom.core.grid.Settings;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.NoSuchElementException;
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
        try (var database = new HikariDataSource()) {
            database.setJdbcUrl(TestServer.newDatabase());
            database.setUsername("test");
            database.setPassword("test");
            try (var system = new GridSystem(database, folder, new Settings(2, 1000, Duration.ofMillis(300), Duration.ofSeconds(10), 10), (who, right, part) -> true)) {
                var period = new Period(Instant.parse("2031-05-01T00:00:00Z"), Instant.parse("2031-05-02T00:00:00Z"));
                var draft = system.grids("Ada").change(new NewStudy("Week 18", period, ZoneId.of("UTC"), null)).id();
                var job = system.jobs().start("Ada", "nothing", null, work -> new Nothing()).id();
                assertThat(system.grids("Ada").drafts()).hasSize(1);
                while (!system.grids("Ada").drafts().isEmpty() || exists(() -> system.jobs().status("Ada", job))) {
                    Thread.sleep(20);
                }
                assertThat(exists(() -> system.grids("Ada").draft(draft))).isFalse();
            }
        }
    }
}
