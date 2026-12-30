package io.github.arnebdt.cimnemom.settings;

import io.github.arnebdt.cimnemom.text.Datatypes;
import io.github.arnebdt.cimnemom.text.TextLimits;
import io.github.arnebdt.cimnemom.web.AccessSettings;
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
    /** A session without a time limit never ends. */
    private static final List<Time> TIMES = List.of(new Time("server.servlet.session.timeout", ChronoUnit.SECONDS, Duration.ofSeconds(1), Duration.ofDays(365)),
            new Time("spring.lifecycle.timeout-per-shutdown-phase", ChronoUnit.MILLIS, Range.SHORT, Range.DAY));

    /** @param unit the unit that Spring Boot uses for a number without a unit */
    private record Time(String name, ChronoUnit unit, Duration minimum, Duration maximum) {

        /** @return the value, or null if the operator did not select one */
        Duration value(Environment environment) {
            var text = environment.getProperty(name);
            if (text == null || text.isBlank()) {
                return null;
            }
            try {
                return Range.time(name, DurationStyle.detectAndParse(text.strip(), unit), minimum, maximum);
            } catch (Range.IncorrectSettingException e) {
                throw e;
            } catch (IllegalArgumentException | ArithmeticException e) {
                throw new Range.IncorrectSettingException("The setting " + name + " has the value " + text + ", which is not a time. It must be from "
                        + Range.text(minimum) + " to " + Range.text(maximum) + ".");
            }
        }
    }

    /** This occurs before the service makes its other objects. Thus no port is open. */
    @Bean
    static BeanFactoryPostProcessor serverLimits(Environment environment) {
        return factory -> {
            for (var name : SIZES) {
                Range.size(name, environment.getProperty(name, DataSize.class), Range.BYTE, LARGEST_ARRAY);
            }
            Range.number(PARAMETERS, environment.getProperty(PARAMETERS, Integer.class), 1, Integer.MAX_VALUE);
            TIMES.forEach(time -> time.value(environment));
            TextLimits.configure(Binder.get(environment).bindOrCreate("access", AccessSettings.class).texts());
            Datatypes.install();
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
        TIMES.forEach(time -> add(values, time.name(), time.value(environment)));
        LOG.info("The limits of this service: {}.", String.join(", ", values));
        var swallow = environment.getProperty(SWALLOW, DataSize.class);
        var update = environment.getProperty(UPDATE, DataSize.class);
        if (swallow != null && update != null && swallow.compareTo(update) < 0) {
            LOG.warn("The setting {} is smaller than {}. Then a client cannot read the reason if the service rejects its request.", SWALLOW, UPDATE);
        }
        records.stream().filter(Compared.class::isInstance).flatMap(settings -> ((Compared) settings).disagreements().stream()).forEach(LOG::warn);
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
