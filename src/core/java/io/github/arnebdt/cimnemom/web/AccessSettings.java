package io.github.arnebdt.cimnemom.web;

import io.github.arnebdt.cimnemom.settings.Range;
import io.github.arnebdt.cimnemom.text.TextLimits;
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
 * @param maxNameGrowth how many times longer than its text all names of a query, an update or a file can be. A prefix makes a name longer.
 * @param maxWarnings  the number of warnings about one text in the log
 */
@ConfigurationProperties("access")
public record AccessSettings(
        @DefaultValue({"https://arne-bdt.github.io", "http://localhost:5173"}) List<String> queryOrigins,
        @DefaultValue List<String> allowedHosts,
        @DefaultValue("1MB") DataSize maxBodySize,
        @DefaultValue("64MB") DataSize maxUpdateSize,
        @DefaultValue("32") int maxNameGrowth,
        @DefaultValue("100") int maxWarnings) {

    /** The service keeps these requests in one array. */
    private static final DataSize LARGEST = DataSize.ofBytes(Integer.MAX_VALUE);

    // [impl->dsn~limit-settings~1]
    public AccessSettings {
        Range.size("access.max-body-size", maxBodySize, Range.BYTE, LARGEST);
        Range.size("access.max-update-size", maxUpdateSize, Range.BYTE, LARGEST);
        Range.number("access.max-name-growth", maxNameGrowth, 1, Range.MANY);
        Range.number("access.max-warnings", maxWarnings, 1, Range.MANY);
    }

    /** The limits for the readers of texts */
    // [impl->dsn~name-growth~1]
    // [impl->dsn~log-warnings~1]
    public TextLimits texts() {
        return new TextLimits(maxNameGrowth, maxBodySize.toBytes(), maxWarnings);
    }
}
