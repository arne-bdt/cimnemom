package io.github.arnebdt.cimnemom.nmm.web;

import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.web.AccessSettings;
import io.github.arnebdt.cimnemom.web.LimitedInputStream;
import io.github.arnebdt.cimnemom.web.SizeLimit;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import org.springframework.stereotype.Component;

/** The bodies of the requests that import something, with their limits. */
// [impl->dsn~request-limits~4]
// [impl->dsn~import-files~1]
@Component
final class ImportBodies {

    private final long largest;
    private final long largestInMemory;
    private final long small;
    private final int files;
    private final long speed;
    private final Duration speedTime;

    ImportBodies(NmmSettings settings, AccessSettings access) {
        this.largest = settings.maxImportSize().toBytes();
        this.largestInMemory = access.maxUpdateSize().toBytes();
        this.small = access.maxBodySize().toBytes();
        this.files = settings.maxImportFiles();
        this.speed = settings.minImportSpeed().toBytes();
        this.speedTime = settings.importSpeedTime();
    }

    /** The limit for all files of a request that the service can read as a stream. */
    private SizeLimit size() {
        return new SizeLimit(largest, "nmm.max-import-size");
    }

    /** The limit for all files of a request that the service must keep in memory. */
    private SizeLimit sizeInMemory() {
        return new SizeLimit(largestInMemory, "access.max-update-size");
    }

    long largestInMemory() {
        return largestInMemory;
    }

    /** A body with not more bytes does not count in the memory of the imports. */
    long small() {
        return small;
    }

    private InputStream steady(HttpServletRequest request) throws IOException {
        return new SteadyInputStream(request.getInputStream(), speed, speedTime, "nmm.min-import-speed");
    }

    /** The body of a request that the service can read as a stream. */
    InputStream stream(HttpServletRequest request) throws IOException {
        return new LimitedInputStream(steady(request), size());
    }

    /** The body of a request whose content must stay in memory. */
    InputStream small(HttpServletRequest request) throws IOException {
        return new LimitedInputStream(steady(request), sizeInMemory());
    }

    /** The limits for the files in an archive */
    Archives.Limits archive() {
        return new Archives.Limits(size(), files, "nmm.max-import-files");
    }

    Archives.Limits smallArchive() {
        return new Archives.Limits(sizeInMemory(), files, "nmm.max-import-files");
    }
}
