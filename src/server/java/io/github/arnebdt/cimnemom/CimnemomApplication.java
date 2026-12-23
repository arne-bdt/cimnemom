package io.github.arnebdt.cimnemom;

import org.apache.jena.query.ARQ;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/** The cimnemom server. */
@SpringBootApplication
@ConfigurationPropertiesScan
public class CimnemomApplication {

    static {
        // A query or a SHACL rule must not send requests to other servers.
        // [impl->dsn~no-remote-access~1]
        ARQ.init();
        ARQ.globalServiceAllowed = false;
    }

    public static void main(String[] args) {
        SpringApplication.run(CimnemomApplication.class, args);
    }
}
