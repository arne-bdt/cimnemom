package io.github.arnebdt.cimnemom;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

/**
 * The settings of the server.
 *
 * @param dataDirectory     the directory that contains all datasets
 * @param profilesDirectory the directory with the RDFS files of the CIM profiles, or null
 * @param queryTimeout      the time limit for a query or an update
 * @param maxImportSize     the size limit for the content of one import after decompression
 * @param queryOrigins      the web sites that can send queries from a browser
 * @param allowedHosts      the host names that clients use for this server
 */
@ConfigurationProperties("cimnemom")
public record ServerSettings(
        @DefaultValue("data") Path dataDirectory,
        Path profilesDirectory,
        @DefaultValue("60s") Duration queryTimeout,
        @DefaultValue("4GB") DataSize maxImportSize,
        @DefaultValue({"https://arne-bdt.github.io", "http://localhost:5173"}) List<String> queryOrigins,
        @DefaultValue({"localhost", "127.0.0.1", "[::1]"}) List<String> allowedHosts) {
}
