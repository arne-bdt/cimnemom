package io.github.arnebdt.cimnemom.settings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;

// [utest->dsn~limit-settings~1]
class RangeTest {

    @Test
    void aMessageNamesTheSettingTheValueAndTheRange() {
        assertThatThrownBy(() -> Range.number("a.b", 11, 1, 10)).hasMessage("The setting a.b has the value 11. It must be from 1 to 10.");
        assertThatThrownBy(() -> Range.time("a.time", Duration.ofSeconds(-1), Range.SHORT, Duration.ofHours(36))).hasMessage("The setting a.time has the value -1s. It must be from 1ms to 36h.");
        assertThatThrownBy(() -> Range.size("a.size", DataSize.ofMegabytes(1025), Range.BYTE, DataSize.ofGigabytes(1))).hasMessage("The setting a.size has the value 1025MB. It must be from 1B to 1GB.");
    }

    @Test
    void theLimitsOfTheRangeAreCorrect() {
        assertThat(Range.number("a", 1, 1, 10)).isEqualTo(1);
        assertThat(Range.number("a", 10, 1, 10)).isEqualTo(10);
        assertThat(Range.number("a", null, 1, 10)).isNull();
    }

    @Test
    void anOperatorCanReadTheValues() {
        assertThat(List.of(Duration.ZERO, Duration.ofMillis(1500), Duration.ofSeconds(90), Duration.ofMinutes(5), Duration.ofHours(1), Duration.ofDays(7), Duration.ofNanos(1), Duration.ofDays(999_999_999_999L)).stream()
                .map(Range::text)).containsExactly("0s", "1500ms", "90s", "5m", "1h", "7d", "PT0.000000001S", "999999999999d");
        assertThat(List.of(DataSize.ofBytes(0), DataSize.ofBytes(1025), DataSize.ofKilobytes(64), DataSize.ofTerabytes(2048)).stream().map(Range::text))
                .containsExactly("0B", "1025B", "64KB", "2048TB");
    }

    /** A text can be a password or an address with one. */
    @Test
    void theLogContainsNoTexts() {
        record Inside(int someNumber, String secret) {
        }
        record Settings(Inside inside, Duration longTime, Integer absent, boolean isActive, String url, Path file, List<Integer> list) {
        }
        var values = new ArrayList<String>();
        SettingsConfiguration.addLimits(values, "x", new Settings(new Inside(3, "s1"), Duration.ofSeconds(1), null, true, "s2", Path.of("s3"), List.of(4)));
        assertThat(values).containsExactly("x.inside.some-number=3", "x.long-time=1s", "x.is-active=true");
    }
}
