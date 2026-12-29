package io.github.arnebdt.cimnemom.powsybl;

import io.github.arnebdt.cimnemom.settings.Range;
import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The settings of this service.
 *
 * @param nmmUrl       the address of the NMM service. A request cannot select a different address.
 * @param timeout      the time limit for one answer of the NMM service
 * @param calculations the number of calculations at the same time. With 0, it is a third of the processors, but not less than 2.
 * @param networks     the number of networks that stay in memory for the next calculation
 * @param places       the largest number of places in the report about the free capacity
 * @param version      the versions of the libraries
 */
@ConfigurationProperties("powsybl")
public record PowsyblSettings(
        @DefaultValue("http://localhost:8080") URI nmmUrl,
        @DefaultValue("5m") Duration timeout,
        @DefaultValue("0") int calculations,
        @DefaultValue("2") int networks,
        @DefaultValue("20000") int places,
        String version) {

    // [impl->dsn~limit-settings~1]
    public PowsyblSettings {
        Range.time("powsybl.timeout", timeout, Range.SHORT, Range.DAY);
        Range.number("powsybl.calculations", calculations, 0, Range.MANY);
        Range.number("powsybl.networks", networks, 0, Range.MANY);
        Range.number("powsybl.places", places, 1, 1_000_000);
        calculations = calculations > 0 ? calculations : Math.max(2, Runtime.getRuntime().availableProcessors() / 3);
    }
}
