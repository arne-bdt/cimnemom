package io.github.arnebdt.cimnemom.nmm.config;

import io.github.arnebdt.cimnemom.data.Database;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

/**
 * The settings of the NMM service.
 *
 * @param storeUrl          the address of the store
 * @param storeTimeout      the time limit for the start of an answer of the store
 * @param database          the PostgreSQL database for the exchange log
 * @param schemasDirectory  the directory with the RDFS files for new datasets, or null if a new dataset has no schemas
 * @param mapDirectory      the directory with the file map.pmtiles for the background of the map, or null
 * @param resultProfiles    the short names of the profiles whose data comes from a calculation
 * @param solutionProfile   the short name of the profile that contains the result of a power flow
 * @param validationThreads the number of validations at the same time
 * @param maxImportSize     the size limit for the content of one request after decompression
 * @param eventInterval     the time between two examinations of the branches for the clients that subscribed to a context
 * @param projectInterval   the time between two examinations of the open projects
 * @param modules           the names and the addresses of the modules for calculations
 * @param calculationTimeout the time limit for one calculation
 */
@ConfigurationProperties("nmm")
public record NmmSettings(
        @DefaultValue("http://localhost:8081") URI storeUrl,
        @DefaultValue("5m") Duration storeTimeout,
        Database.Settings database,
        Path schemasDirectory,
        Path mapDirectory,
        @DefaultValue List<String> resultProfiles,
        @DefaultValue("SV") String solutionProfile,
        @DefaultValue("2") int validationThreads,
        @DefaultValue("4GB") DataSize maxImportSize,
        @DefaultValue("1s") Duration eventInterval,
        @DefaultValue("5s") Duration projectInterval,
        @DefaultValue Map<String, URI> modules,
        @DefaultValue("30m") Duration calculationTimeout) {
}
