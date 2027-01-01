package io.github.arnebdt.cimnemom.core.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class EntriesTest {

    private static final UUID A = new UUID(0, 1);
    private static final UUID B = new UUID(0, 2);

    private static Entry entry(int from, int until, UUID version) {
        return new Entry("p", hour(from), hour(until), version);
    }

    private static Instant hour(int hour) {
        return Instant.EPOCH.plusSeconds(3600L * hour);
    }

    @Test
    void aNewEntryCutsOlderOnes() {
        var day = Entries.of(List.of(entry(0, 24, A)));
        assertThat(day.with(entry(5, 6, B)).of("p")).containsExactly(entry(0, 5, A), entry(5, 6, B), entry(6, 24, A));
        assertThat(day.without("p", hour(0), hour(23)).of("p")).containsExactly(entry(23, 24, A));
        assertThat(day.with(entry(5, 6, B)).with(entry(5, 6, A))).as("joins neighbours").isEqualTo(day);
        assertThat(day.without("p", Instant.MIN, Instant.MAX)).isEqualTo(Entries.NONE);
        assertThat(day.at(hour(24)).all()).as("the end is not included").isEmpty();
    }

    @Test
    void refusesPeriodsThatTheDatabaseCannotKeep() {
        assertThatThrownBy(() -> entry(1, 1, A)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Entry("p", Instant.ofEpochSecond(0, 1), Instant.MAX, A)).isInstanceOf(IllegalArgumentException.class);
    }

    /** The model is one version for each hour. */
    @Test
    void operatesLikeAListOfHours() {
        var random = new Random(1);
        var entries = Entries.NONE;
        var model = new UUID[24];
        var added = new ArrayList<Entry>();
        for (int i = 0; i < 20_000; i++) {
            int from = random.nextInt(24);
            int until = from + 1 + random.nextInt(24 - from);
            var version = random.nextInt(3) == 0 ? null : new UUID(0, random.nextInt(3));
            entries = version == null ? entries.without("p", hour(from), hour(until)) : entries.with(entry(from, until, version));
            Arrays.fill(model, from, until, version);
            var all = entries.of("p");
            if (version != null) {
                added.add(entry(from, until, version));
            } else {
                added.clear();
                added.addAll(all);
            }
            assertThat(Entries.of(added)).isEqualTo(entries);
            for (int hour = 0; hour < 24; hour++) {
                var found = entries.at(hour(hour)).all();
                assertThat(found.isEmpty() ? null : found.getFirst().version()).isEqualTo(model[hour]);
            }
            for (int next = 1; next < all.size(); next++) {
                var last = all.get(next - 1);
                assertThat(last.until()).isBeforeOrEqualTo(all.get(next).from());
                assertThat(last.until().equals(all.get(next).from()) && last.version().equals(all.get(next).version())).isFalse();
            }
        }
    }
}
