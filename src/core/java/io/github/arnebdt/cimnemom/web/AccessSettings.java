package io.github.arnebdt.cimnemom.web;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The clients that can use a service.
 *
 * @param queryOrigins the web sites that can send queries from a browser
 * @param allowedHosts the host names that clients use for this service, together with the names for the same computer
 */
@ConfigurationProperties("access")
public record AccessSettings(
        @DefaultValue({"https://arne-bdt.github.io", "http://localhost:5173"}) List<String> queryOrigins,
        @DefaultValue List<String> allowedHosts) {
}
