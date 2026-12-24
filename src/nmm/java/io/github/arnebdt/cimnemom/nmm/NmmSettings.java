package io.github.arnebdt.cimnemom.nmm;

import io.github.arnebdt.cimnemom.data.Database;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

/**
 * The settings of the NMM service.
 *
 * @param storeUrl          the address of the store
 * @param storeTimeout      the time limit for the start of an answer of the store
 * @param database          the PostgreSQL database for the exchange log
 * @param profilesDirectory the directory with the RDFS files of the CIM profiles, or null for CGMES 3.0
 * @param maxImportSize     the size limit for the content of one request after decompression
 */
@ConfigurationProperties("nmm")
record NmmSettings(
        @DefaultValue("http://localhost:8081") URI storeUrl,
        @DefaultValue("5m") Duration storeTimeout,
        Database.Settings database,
        Path profilesDirectory,
        @DefaultValue("4GB") DataSize maxImportSize) {
}
