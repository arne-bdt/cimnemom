package io.github.arnebdt.cimnemom.settings;

import io.github.arnebdt.cimnemom.version.GraphTasks;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/** Gives the settings for large graphs to the threads. Only a service that has such work uses this class. */
// [impl->dsn~graph-tasks~2]
@Configuration(proxyBeanMethods = false)
public class WorkConfiguration {

    /** The threads must have their number before an object uses them. Thus this occurs before the service makes its other objects. */
    @Bean
    static BeanFactoryPostProcessor workLimits(Environment environment) {
        return factory -> {
            var work = Binder.get(environment).bindOrCreate("work", WorkSettings.class);
            GraphTasks.configure(work);
            factory.registerSingleton("workSettings", work);
        };
    }
}
