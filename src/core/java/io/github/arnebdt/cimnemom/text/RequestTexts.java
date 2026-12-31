package io.github.arnebdt.cimnemom.text;

import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.jena.riot.SysRIOT;
import org.apache.jena.riot.system.ErrorHandler;
import org.apache.jena.riot.system.ErrorHandlerFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The texts of one request, with the limits for all of them together. It writes the first warnings into the log, and at the end the number of the other
 * ones. Many threads can read the texts at the same time.
 */
// [impl->dsn~log-warnings~2]
// [impl->dsn~file-limits~2]
public final class RequestTexts implements AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(RequestTexts.class);
    private static final ErrorHandler ERRORS = ErrorHandlerFactory.errorHandlerSimple();
    /** A warning can repeat a part of the text. */
    private static final int LONGEST = 500;

    private final String request;
    private final TextLimits limits = TextLimits.current();
    private final int maximum = limits.warnings();
    private final AtomicLong number = new AtomicLong();
    private final AtomicLong time = new AtomicLong();
    private final AtomicLong bytes = new AtomicLong();

    /** @param request the name of the request for the log. A request with only one text can have the name of this text. */
    public RequestTexts(String request) {
        this.request = shortened(request);
    }

    private static String shortened(String text) {
        return text.length() > LONGEST ? text.substring(0, LONGEST) + "..." : text;
    }

    /**
     * Get the handler for one text. An error becomes an exception.
     *
     * @param name the name of the text for the log
     */
    public ErrorHandler warnings(String name) {
        return new ErrorHandler() {
            @Override
            public void warning(String message, long line, long column) {
                if (number.incrementAndGet() <= maximum) {
                    LOG.warn("{}: {}", shortened(name), shortened(SysRIOT.fmtMessage(message, line, column)));
                }
            }

            @Override
            public void error(String message, long line, long column) {
                ERRORS.error(message, line, column);
            }

            @Override
            public void fatal(String message, long line, long column) {
                ERRORS.fatal(message, line, column);
            }
        };
    }

    /**
     * Add the work for a part of a text, or for a calculation with the texts.
     *
     * @throws VersionException if the work needs too much time. This is a problem of the complete request, thus the service does not read the other files.
     */
    void add(long moreTime, long moreBytes) {
        long permitted = limits.readTime().toNanos() + (long) (bytes.addAndGet(moreBytes) * (1e9 / limits.readSpeed()));
        if (time.addAndGet(moreTime) > permitted) {
            throw new VersionException(Code.TOO_LARGE, "The service needs too much time to read or compare this data. It permits " + Duration.ofNanos(permitted).toSeconds()
                    + " s of processor time for this size (settings access.max-read-time and access.min-read-speed).");
        }
    }

    /** Tell how many warnings are not in the log. */
    @Override
    public void close() {
        long all = number.get();
        if (all > maximum) {
            LOG.warn("{}: {} more warnings are not in the log. The limit for one request is {} (access.max-warnings).", request, all - maximum, maximum);
        }
    }
}
