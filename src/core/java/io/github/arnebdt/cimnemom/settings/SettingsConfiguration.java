package io.github.arnebdt.cimnemom.settings;

import io.github.arnebdt.cimnemom.version.GraphTasks;
import java.lang.reflect.InvocationTargetException;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.boot.context.event.ApplicationStartedEvent;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.util.unit.DataSize;

/** Examines the limits of the web server, and writes all effective limits of a service into the log. */
// [impl->dsn~limit-settings~1]
@Configuration(proxyBeanMethods = false)
public class SettingsConfiguration {

    private static final Logger LOG = LoggerFactory.getLogger(SettingsConfiguration.class);
    /** The web server cannot use a larger number of bytes. */
    static final DataSize LARGEST_ARRAY = DataSize.ofBytes(Integer.MAX_VALUE);
    private static final String SWALLOW = "server.tomcat.max-swallow-size";
    private static final String UPDATE = "access.max-update-size";
    /** The limits of the web server for a size. Tomcat reads a negative number as "no limit". */
    private static final List<String> SIZES = List.of("server.max-http-request-header-size", "server.tomcat.max-http-response-header-size",
            SWALLOW, "server.tomcat.max-http-form-post-size");
    private static final String PARAMETERS = "server.tomcat.max-parameter-count";
    private static final String SESSION = "server.servlet.session.timeout";
    private static final String STOP = "spring.lifecycle.timeout-per-shutdown-phase";

    /** This occurs before the service makes its other objects. Thus no port is open. */
    @Bean
    static BeanFactoryPostProcessor serverLimits(Environment environment) {
        return factory -> {
            for (var name : SIZES) {
                Range.size(name, environment.getProperty(name, DataSize.class), Range.BYTE, LARGEST_ARRAY);
            }
            Range.number(PARAMETERS, environment.getProperty(PARAMETERS, Integer.class), 1, Integer.MAX_VALUE);
            Range.time(SESSION, time(environment, SESSION), Duration.ofSeconds(1), Duration.ofDays(365));
            Range.time(STOP, time(environment, STOP), Range.SHORT, Range.DAY);
            var work = Binder.get(environment).bindOrCreate("work", WorkSettings.class);
            // The threads must have their number before an object uses them.
            GraphTasks.configure(work);
            factory.registerSingleton("workSettings", work);
        };
    }

    @EventListener
    void started(ApplicationStartedEvent event) {
        var context = event.getApplicationContext();
        var records = context.getBeansWithAnnotation(ConfigurationProperties.class).values().stream()
                .filter(settings -> settings instanceof Record && settings.getClass().getName().startsWith("io.github.arnebdt.cimnemom.")).toList();
        var values = new ArrayList<String>();
        values.add("processors=" + Runtime.getRuntime().availableProcessors());
        values.add("java-memory=" + Range.text(Range.javaMemory()));
        records.forEach(settings -> addLimits(values, settings.getClass().getAnnotation(ConfigurationProperties.class).value(), (Record) settings));
        var environment = context.getEnvironment();
        SIZES.forEach(name -> add(values, name, environment.getProperty(name, DataSize.class)));
        add(values, PARAMETERS, environment.getProperty(PARAMETERS, Integer.class));
        List.of(SESSION, STOP).forEach(name -> add(values, name, time(environment, name)));
        LOG.info("The limits of this service: {}.", String.join(", ", values));
        long memory = records.stream().filter(Compared.class::isInstance).mapToLong(settings -> ((Compared) settings).memory().toBytes()).sum();
        if (memory > Range.javaMemory().toBytes() / 4 * 3) {
            LOG.warn("The limits store.unsaved-limit, nmm.import-memory and work.result-memory of this service have a sum of {}. Together, they must not be more than three "
                    + "quarters of the Java memory of {}. Otherwise the service possibly has no free memory.", Range.text(DataSize.ofBytes(memory)), Range.text(Range.javaMemory()));
        }
        var swallow = environment.getProperty(SWALLOW, DataSize.class);
        var update = environment.getProperty(UPDATE, DataSize.class);
        if (swallow != null && update != null && swallow.compareTo(update) < 0) {
            LOG.warn("The setting {} is smaller than {}. Then a client cannot read the reason if the service rejects its request.", SWALLOW, UPDATE);
        }
        records.stream().filter(Compared.class::isInstance).flatMap(settings -> ((Compared) settings).disagreements().stream()).forEach(LOG::warn);
    }

    /** A session without a time limit never ends. Spring Boot reads its number without a unit as seconds, and the other time as milliseconds. */
    private static Duration time(Environment environment, String name) {
        var text = environment.getProperty(name);
        return text == null ? null : DurationStyle.detectAndParse(text.strip(), name.equals(SESSION) ? ChronoUnit.SECONDS : ChronoUnit.MILLIS);
    }

    /** Only numbers, times, sizes and switches. A password is a text, thus it can never be in this list. */
    static void addLimits(List<String> values, String prefix, Record settings) {
        for (var component : settings.getClass().getRecordComponents()) {
            var name = prefix + "." + component.getName().replaceAll("([A-Z])", "-$1").toLowerCase(Locale.ROOT);
            try {
                var method = component.getAccessor();
                method.setAccessible(true);
                var value = method.invoke(settings);
                if (value instanceof Record nested) {
                    addLimits(values, name, nested);
                } else {
                    add(values, name, value);
                }
            } catch (IllegalAccessException | InvocationTargetException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    private static void add(List<String> values, String name, Object value) {
        switch (value) {
            case Duration time -> values.add(name + "=" + Range.text(time));
            case DataSize size -> values.add(name + "=" + Range.text(size));
            case Number number -> values.add(name + "=" + number);
            case Boolean isActive -> values.add(name + "=" + isActive);
            case null, default -> { }
        }
    }
}
