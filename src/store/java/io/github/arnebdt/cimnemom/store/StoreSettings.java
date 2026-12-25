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
 * @param snapshotRetention the time after which the server can delete a snapshot from the database
 * @param temporaryBranchTimeout the time without a use, after which the server discards a temporary branch
 * @param vocabulary      the start of the names of the graphs with schemas
 */
@ConfigurationProperties("store")
public record StoreSettings(
        Database.Settings database,
        @DefaultValue("60s") Duration queryTimeout,
        @DefaultValue("1s") Duration refreshInterval,
        @DefaultValue("7d") Duration snapshotRetention,
        @DefaultValue("24h") Duration temporaryBranchTimeout,
        @DefaultValue("cgmes:schema:") String vocabulary) {
}
