package io.github.arnebdt.cimnemom.store;

import io.github.arnebdt.cimnemom.data.Database;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The settings of the store.
 *
 * @param database        the PostgreSQL database with the event logs
 * @param queryTimeout    the time limit for a query, an update or a validation
 * @param refreshInterval the time between two searches for changes of other servers
 * @param unloadAfter     the time without a use, after which the data of a dataset leaves the memory
 */
@ConfigurationProperties("store")
public record StoreSettings(
        Database.Settings database,
        @DefaultValue("60s") Duration queryTimeout,
        @DefaultValue("1s") Duration refreshInterval,
        @DefaultValue("30m") Duration unloadAfter) {
}
