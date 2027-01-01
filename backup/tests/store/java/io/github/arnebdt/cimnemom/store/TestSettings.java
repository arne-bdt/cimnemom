package io.github.arnebdt.cimnemom.store;

import java.time.Duration;
import org.springframework.util.unit.DataSize;

/** Settings for the tests. */
final class TestSettings {

    private TestSettings() {
    }

    static StoreSettings.TemporaryData temporaryData() {
        return new StoreSettings.TemporaryData(1000, DataSize.ofGigabytes(20), DataSize.ofGigabytes(5), Duration.ofMinutes(5));
    }
}
