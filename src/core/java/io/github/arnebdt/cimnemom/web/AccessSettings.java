package io.github.arnebdt.cimnemom.web;

import io.github.arnebdt.cimnemom.settings.Range;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

/**
 * The clients that can use a service.
 *
 * @param queryOrigins the web sites that can send queries from a browser
 * @param allowedHosts the host names that clients use for this service, together with the names for the same computer
 * @param maxBodySize  the size limit for a request that the service keeps in memory, for example a query
 * @param maxUpdateSize the size limit for a request with changes as text
 */
@ConfigurationProperties("access")
public record AccessSettings(
        @DefaultValue({"https://arne-bdt.github.io", "http://localhost:5173"}) List<String> queryOrigins,
        @DefaultValue List<String> allowedHosts,
        @DefaultValue("1MB") DataSize maxBodySize,
        @DefaultValue("64MB") DataSize maxUpdateSize) {

    /** The service keeps these requests in one array. */
    private static final DataSize LARGEST = DataSize.ofBytes(Integer.MAX_VALUE);

    // [impl->dsn~limit-settings~1]
    public AccessSettings {
        Range.size("access.max-body-size", maxBodySize, Range.BYTE, LARGEST);
        Range.size("access.max-update-size", maxUpdateSize, Range.BYTE, LARGEST);
    }
}
