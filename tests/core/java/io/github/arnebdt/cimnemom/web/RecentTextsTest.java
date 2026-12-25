package io.github.arnebdt.cimnemom.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

// [utest->dsn~query-cache~1]
class RecentTextsTest {

    private final AtomicInteger calculations = new AtomicInteger();
    private final RecentTexts<Integer> recent = new RecentTexts<>(10);

    private int length(String text) {
        return recent.get(text, key -> {
            calculations.incrementAndGet();
            return key.length();
        });
    }

    @Test
    void keepsTheTextsOfTheLastRequests() {
        length("aaaa");
        length("bbbb");
        length("aaaa");
        assertThat(calculations).hasValue(2);
        // There is no space for three texts. Nobody used "bbbb" after "aaaa".
        length("cccc");
        length("aaaa");
        assertThat(calculations).hasValue(3);
        length("bbbb");
        assertThat(calculations).hasValue(4);
        assertThat(recent.size()).isEqualTo(2);
    }

    @Test
    void doesNotKeepLargeTextsAndErrors() {
        assertThat(length("x".repeat(100_000))).isEqualTo(100_000);
        assertThat(length("12345678901")).isEqualTo(11);
        assertThat(recent.size()).isZero();
        assertThatThrownBy(() -> recent.get("a", key -> {
            throw new IllegalArgumentException();
        })).isInstanceOf(IllegalArgumentException.class);
        assertThat(length("a")).isEqualTo(1);
    }
}
