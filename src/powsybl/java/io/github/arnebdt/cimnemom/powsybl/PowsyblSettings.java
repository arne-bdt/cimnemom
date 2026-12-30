package io.github.arnebdt.cimnemom.powsybl;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.arnebdt.cimnemom.settings.Range;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The settings of this service.
 *
 * @param nmmUrl              the address of the NMM service. A request cannot select a different address.
 * @param timeout             the time limit for one answer of the NMM service
 * @param calculations        the number of power flows at the same time. With 0, it is a third of the processors, but not less than 2.
 * @param networks            the number of networks that stay in memory for the next calculation
 * @param places              the largest number of places in the report about the free capacity
 * @param reports             the number of reports about outages or the free capacity at the same time
 * @param reportThreads       the number of threads of one report
 * @param queryThreads        the number of queries at the same time, for all calculations together
 * @param uploads             the number of results that the module sends at the same time
 * @param waitingResults      the number of results that wait for their storage
 * @param reportEntries       the number of entries in the reports of all calculations in memory
 * @param kept                the number of calculations in memory
 * @param statusWait          how long a request for the status waits for a change
 * @param progressInterval    the shortest time between two messages about the progress
 * @param parallelFrom        a report with fewer cases uses only one thread
 * @param maxViolations       the largest number of violated limits in a result
 * @param maxOutages          the largest number of outages with a problem in a report
 * @param maxOutageViolations the largest number of violated limits for each of these outages
 * @param version             the versions of the libraries
 */
// [impl->dsn~capability-limits~1]
@ConfigurationProperties("powsybl")
public record PowsyblSettings(
        @DefaultValue("http://localhost:8080") URI nmmUrl,
        @DefaultValue("5m") Duration timeout,
        @DefaultValue("0") int calculations,
        @DefaultValue("2") int networks,
        @DefaultValue("20000") int places,
        @DefaultValue("1") int reports,
        Integer reportThreads,
        @DefaultValue("8") int queryThreads,
        Integer uploads,
        Integer waitingResults,
        @DefaultValue("200000") int reportEntries,
        @DefaultValue("1000") int kept,
        @DefaultValue("20s") Duration statusWait,
        @DefaultValue("1s") Duration progressInterval,
        @DefaultValue("50") int parallelFrom,
        @DefaultValue("50") int maxViolations,
        @DefaultValue("1000") int maxOutages,
        @DefaultValue("10") int maxOutageViolations,
        String version) {

    /**
     * A limit that a client can notice. The names after the point are the same for each module.
     *
     * @param unit s for a time, or null for a number
     */
    record Limit(String setting, long value, @JsonInclude(JsonInclude.Include.NON_NULL) String unit) {
        private Limit(String setting, long value) {
            this(setting, value, null);
        }
    }

    // [impl->dsn~limit-settings~1]
    public PowsyblSettings {
        int processors = Runtime.getRuntime().availableProcessors();
        Range.time("powsybl.timeout", timeout, Range.SHORT, Range.DAY);
        Range.number("powsybl.calculations", calculations, 0, Range.MANY);
        Range.number("powsybl.networks", networks, 0, Range.MANY);
        Range.number("powsybl.places", places, 1, 1_000_000);
        calculations = calculations > 0 ? calculations : Math.max(2, processors / 3);
        Range.number("powsybl.reports", reports, 1, Range.MANY);
        reportThreads = Range.number("powsybl.report-threads", reportThreads, Math.max(2, processors / 2), 1, Range.MANY);
        Range.number("powsybl.query-threads", queryThreads, 1, Range.MANY);
        uploads = Range.number("powsybl.uploads", uploads, calculations, 1, Range.MANY);
        waitingResults = Range.number("powsybl.waiting-results", waitingResults, Math.max(8, 2 * calculations), 1, 2 * Range.MANY);
        Range.number("powsybl.report-entries", reportEntries, 1000, 100_000_000);
        Range.number("powsybl.kept", kept, 1, 1_000_000);
        Range.time("powsybl.status-wait", statusWait, Range.SHORT, Duration.ofHours(1));
        Range.time("powsybl.progress-interval", progressInterval, Range.SHORT, Duration.ofHours(1));
        Range.number("powsybl.parallel-from", parallelFrom, 1, 1_000_000);
        Range.number("powsybl.max-violations", maxViolations, 1, 1_000_000);
        Range.number("powsybl.max-outages", maxOutages, 1, 1_000_000);
        Range.number("powsybl.max-outage-violations", maxOutageViolations, 1, 1_000_000);
    }

    // [impl->dsn~calculation-module-interface~10]
    List<Limit> limits() {
        return List.of(new Limit("powsybl.max-violations", maxViolations), new Limit("powsybl.max-outages", maxOutages), new Limit("powsybl.max-outage-violations", maxOutageViolations),
                new Limit("powsybl.places", places), new Limit("powsybl.calculations", calculations), new Limit("powsybl.reports", reports), new Limit("powsybl.kept", kept),
                new Limit("powsybl.status-wait", Math.max(1, statusWait.toSeconds()), "s"));
    }
}
