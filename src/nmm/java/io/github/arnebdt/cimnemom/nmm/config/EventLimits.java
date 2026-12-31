package io.github.arnebdt.cimnemom.nmm.config;

import io.github.arnebdt.cimnemom.settings.Range;
import java.time.Duration;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The limits for the messages about changes.
 *
 * @param maxClients the largest number of clients that wait for messages at the same time
 * @param heartbeat  the time without a message after which the service sends an empty one
 * @param longest    the time after which a client must connect again. It is never shorter than two times the duration of a session.
 * @param batch      the largest number of events of workflows that one search in the database reads
 */
// [impl->dsn~capability-limits~1]
public record EventLimits(
        @DefaultValue("5000") int maxClients,
        @DefaultValue("15s") Duration heartbeat,
        @DefaultValue("1h") Duration longest,
        @DefaultValue("500") int batch) {

    public EventLimits {
        Range.number("nmm.events.max-clients", maxClients, 1, 1_000_000);
        Range.time("nmm.events.heartbeat", heartbeat, Range.SHORT, Range.DAY);
        Range.time("nmm.events.longest", longest, Range.SHORT, Duration.ofDays(30));
        Range.number("nmm.events.batch", batch, 1, Range.MANY);
    }
}
