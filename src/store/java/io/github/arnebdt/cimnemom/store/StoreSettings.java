package io.github.arnebdt.cimnemom.store;

import io.github.arnebdt.cimnemom.data.Database;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The settings of the store.
 *
 * @param database        the PostgreSQL database with the event logs
 * @param queryTimeout    the time limit for a query, an update or a validation
 * @param refreshInterval the time between two searches for changes of other servers
 * @param unionGraphs     the starts of the names of the union graphs, or null for no union graphs
 */
@ConfigurationProperties("store")
public record StoreSettings(
        Database.Settings database,
        @DefaultValue("60s") Duration queryTimeout,
        @DefaultValue("1s") Duration refreshInterval,
        List<String> unionGraphs) {
}
