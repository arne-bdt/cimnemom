package io.github.arnebdt.cimnemom.text;

import org.apache.jena.riot.SysRIOT;
import org.apache.jena.riot.system.ErrorHandler;
import org.apache.jena.riot.system.ErrorHandlerFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Writes the first warnings about one text into the log, and at the end the number of the other ones. An error becomes an exception. */
// [impl->dsn~log-warnings~1]
public final class Warnings implements ErrorHandler, AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(Warnings.class);
    private static final ErrorHandler ERRORS = ErrorHandlerFactory.errorHandlerSimple();
    /** A warning can repeat a part of the text. */
    private static final int LONGEST = 500;

    private final String name;
    private final int maximum = TextLimits.current().warnings();
    private long number;

    /** @param name the name of the text. Many threads read texts at the same time. */
    public Warnings(String name) {
        this.name = name;
    }

    @Override
    public void warning(String message, long line, long column) {
        if (++number <= maximum) {
            var text = SysRIOT.fmtMessage(message, line, column);
            LOG.warn("{}: {}", name, text.length() > LONGEST ? text.substring(0, LONGEST) + "..." : text);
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

    /** Tell how many warnings are not in the log. */
    @Override
    public void close() {
        if (number > maximum) {
            LOG.warn("{}: {} more warnings are not in the log. The limit for one text is {} (access.max-warnings).", name, number - maximum, maximum);
        }
    }
}
