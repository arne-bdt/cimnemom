package io.github.arnebdt.cimnemom.web;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.springframework.boot.tomcat.ConfigurableTomcatWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;

/**
 * Gives a thread of the operating system to each request. Virtual threads share few threads of the operating system, and one that calculates does not release its thread. Thus some
 * long calculations would stop all other requests, also the ones about the health of the service. The operating system divides the processors between all its threads.
 *
 * <p>The pool has no limit of its own. The limit is the number of connections (server.tomcat.max-connections).
 */
// [impl->dsn~request-threads~1]
@Configuration(proxyBeanMethods = false)
public class RequestThreads {

    @Bean(destroyMethod = "shutdown")
    ExecutorService requestThreadPool() {
        return Executors.newCachedThreadPool(Thread.ofPlatform().daemon().name("request-", 0).factory());
    }

    /** This comes after the customizer of Spring Boot, which selects virtual threads. */
    @Bean
    @Order
    WebServerFactoryCustomizer<ConfigurableTomcatWebServerFactory> threadsOfRequests(ExecutorService requestThreadPool) {
        return factory -> factory.addProtocolHandlerCustomizers(handler -> handler.setExecutor(requestThreadPool));
    }
}
