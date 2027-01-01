package io.github.arnebdt.cimnemom.core.grid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.core.api.Period;
import io.github.arnebdt.cimnemom.core.grid.Study.Applies;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class StudyTest {

    /** The day when the summer time starts in Stockholm has 23 hours. */
    private static final Study STUDY = new Study(UUID.randomUUID(), "Week 13", period("2031-03-29T23:00:00Z", "2031-04-05T22:00:00Z"), ZoneId.of("Europe/Stockholm"));

    private static Period period(String from, String until) {
        return new Period(Instant.parse(from), Instant.parse(until));
    }

    @Test
    void theSettingOfTheProfileGivesThePeriod() {
        var time = Instant.parse("2031-03-30T09:40:10Z");
        assertThat(STUDY.period(Applies.STUDY, null)).isEqualTo(STUDY.period());
        assertThat(STUDY.period(Applies.DAY, time)).isEqualTo(period("2031-03-29T23:00:00Z", "2031-03-30T22:00:00Z"));
        assertThat(STUDY.period(Applies.HOUR, time)).isEqualTo(period("2031-03-30T09:00:00Z", "2031-03-30T10:00:00Z"));
        assertThat(STUDY.period(Applies.QUARTER, time)).isEqualTo(period("2031-03-30T09:30:00Z", "2031-03-30T09:45:00Z"));
        assertThat(Duration.between(time, STUDY.period(Applies.MOMENT, time).until())).isEqualTo(Duration.ofMillis(1));
    }

    @Test
    void eachHourOfTheYearHasItsOwnPeriod() {
        var autumn = new Study(UUID.randomUUID(), "Autumn", period("2031-10-25T22:00:00Z", "2031-10-26T23:00:00Z"), ZoneId.of("Europe/Stockholm"));
        // At this time, the clock shows the same hour two times.
        for (var time = autumn.period().from(); time.isBefore(autumn.period().until()); time = time.plusSeconds(900)) {
            var hour = autumn.period(Applies.HOUR, time);
            assertThat(Duration.between(hour.from(), hour.until())).isEqualTo(Duration.ofHours(1));
            assertThat(hour.from()).isBeforeOrEqualTo(time);
            assertThat(hour.until()).isAfter(time);
            assertThat(autumn.period(Applies.QUARTER, time)).isEqualTo(new Period(time, time.plusSeconds(900)));
        }
    }

    @Test
    void aTimeOutsideTheStudyIsAnError() {
        assertThatThrownBy(() -> STUDY.period(Applies.HOUR, Instant.parse("2031-04-05T22:00:00Z"))).isInstanceOfSatisfying(Problem.class, e -> assertThat(e.code()).isEqualTo("outside-the-study"));
        assertThatThrownBy(() -> STUDY.period(Applies.HOUR, null)).isInstanceOfSatisfying(Problem.class, e -> assertThat(e.code()).isEqualTo("no-time"));
    }
}
