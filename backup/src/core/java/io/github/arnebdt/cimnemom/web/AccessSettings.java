package io.github.arnebdt.cimnemom.web;

import io.github.arnebdt.cimnemom.settings.Range;
import io.github.arnebdt.cimnemom.text.TextLimits;
import java.time.Duration;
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
 * @param maxWarnings  the number of warnings about all texts of one request in the log
 * @param maxValueSize the size limit for one value in a file
 * @param maxXmlElementSize the size limit for one start element in XML, with its attributes
 * @param maxXmlDepth  the number of XML elements in each other
 * @param maxXmlNames  the number of different names of XML elements and attributes in one file
 * @param maxReadTime  the limit for the processor time to read and compare all files of one request
 * @param minReadSpeed for this number of bytes, a request gets one second more
 */
@ConfigurationProperties("access")
public record AccessSettings(
        @DefaultValue({"https://arne-bdt.github.io", "http://localhost:5173"}) List<String> queryOrigins,
        @DefaultValue List<String> allowedHosts,
        @DefaultValue("1MB") DataSize maxBodySize,
        @DefaultValue("64MB") DataSize maxUpdateSize,
        @DefaultValue("32") int maxNameGrowth,
        @DefaultValue("100") int maxWarnings,
        @DefaultValue("16MB") DataSize maxValueSize,
        @DefaultValue("64KB") DataSize maxXmlElementSize,
        @DefaultValue("500") int maxXmlDepth,
        @DefaultValue("20000") int maxXmlNames,
        @DefaultValue("30s") Duration maxReadTime,
        @DefaultValue("1MB") DataSize minReadSpeed) {

    /** The service keeps these requests in one array. */
    private static final DataSize LARGEST = DataSize.ofBytes(Integer.MAX_VALUE);

    // [impl->dsn~limit-settings~1]
    public AccessSettings {
        Range.size("access.max-body-size", maxBodySize, Range.BYTE, LARGEST);
        Range.size("access.max-update-size", maxUpdateSize, Range.BYTE, LARGEST);
        Range.number("access.max-name-growth", maxNameGrowth, 1, Range.MANY);
        Range.number("access.max-warnings", maxWarnings, 1, Range.MANY);
        // The readers request blocks of up to 128 KB before they use the first byte.
        Range.size("access.max-value-size", maxValueSize, DataSize.ofKilobytes(256), DataSize.ofGigabytes(1));
        Range.size("access.max-xml-element-size", maxXmlElementSize, DataSize.ofKilobytes(16), DataSize.ofMegabytes(16));
        // The reader of CIMXML needs a part of the stack for each level. A stack of 1 MB is full with approximately 1300 levels.
        Range.number("access.max-xml-depth", maxXmlDepth, 10, 1000);
        Range.number("access.max-xml-names", maxXmlNames, 100, 1_000_000);
        Range.time("access.max-read-time", maxReadTime, Range.SHORT, Range.DAY);
        Range.size("access.min-read-speed", minReadSpeed, DataSize.ofKilobytes(1), DataSize.ofGigabytes(1));
    }

    /** The limits for the readers of texts */
    // [impl->dsn~name-growth~3]
    // [impl->dsn~log-warnings~2]
    // [impl->dsn~file-limits~2]
    public TextLimits texts() {
        return new TextLimits(maxNameGrowth, maxBodySize.toBytes(), maxWarnings, maxValueSize.toBytes(), maxXmlElementSize.toBytes(), maxXmlDepth, maxXmlNames, maxReadTime,
                minReadSpeed.toBytes());
    }
}
