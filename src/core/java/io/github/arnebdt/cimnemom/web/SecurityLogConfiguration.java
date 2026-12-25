package io.github.arnebdt.cimnemom.web;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.net.SyslogAppender;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Map;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;

/** Records the start and the stop of a service, and sends the security log to a syslog server if the operator selected one. */
@Configuration
public class SecurityLogConfiguration implements DisposableBean {

    private final SyslogAppender syslog;
    private boolean isReady;

    /**
     * @param service the name of the service in the syslog messages. The JSON format of Spring Boot already contains it.
     * @param address the host and the port of the syslog server, or an empty text
     */
    SecurityLogConfiguration(@Value("${spring.application.name:cimnemom}") String service, @Value("${security-log.syslog:}") String address) {
        // Without this, a higher level for all messages would hide the successful logins.
        ((Logger) LoggerFactory.getLogger(SecurityLog.NAME)).setLevel(Level.INFO);
        this.syslog = address.isBlank() ? null : connect(address.strip(), service);
    }

    // [impl->dsn~security-log-transport~1]
    private static SyslogAppender connect(String address, String service) {
        var parts = address.split(":(?=\\d+$)");
        var logger = (Logger) LoggerFactory.getLogger(SecurityLog.NAME);
        var appender = new SyslogAppender();
        try {
            // Without this, the log would silently have no receiver.
            InetAddress.getByName(parts[0]);
        } catch (UnknownHostException e) {
            throw new IllegalArgumentException("The setting security-log.syslog contains the unknown host " + parts[0] + ".", e);
        }
        appender.setContext(logger.getLoggerContext());
        appender.setSyslogHost(parts[0]);
        appender.setPort(parts.length == 1 ? 514 : Integer.parseInt(parts[1]));
        appender.setFacility("AUTHPRIV");
        // The message contains all fields. A stack trace needs more than one packet, and no event has one.
        // The protocol itself uses the local time, thus the message contains the time in UTC.
        appender.setSuffixPattern(service + ": %d{yyyy-MM-dd'T'HH:mm:ss.SSS'Z',UTC} %msg");
        appender.setThrowableExcluded(true);
        appender.start();
        logger.addAppender(appender);
        return appender;
    }

    // [impl->dsn~security-events~1]
    @EventListener
    void started(ApplicationReadyEvent event) {
        isReady = true;
        SecurityLog.write("start", true, Map.of());
    }

    @EventListener
    void stopped(ContextClosedEvent event) {
        if (isReady) {
            isReady = false;
            SecurityLog.write("stop", true, Map.of());
        }
    }

    @Override
    public void destroy() {
        if (syslog != null) {
            ((Logger) LoggerFactory.getLogger(SecurityLog.NAME)).detachAppender(syslog);
            syslog.stop();
        }
    }
}
