package io.github.arnebdt.cimnemom.nmm.web;

import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import java.io.IOException;
import java.io.UncheckedIOException;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Sends the background of the map to the web interface.
 *
 * <p>The browser reads small parts of one large file. The operator can replace the file while the service operates.
 */
// [impl->dsn~map-delivery~1]
@Configuration
class MapFiles implements WebMvcConfigurer {

    static final String NAME = "map.pmtiles";

    private final NmmSettings settings;

    MapFiles(NmmSettings settings) {
        this.settings = settings;
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        if (settings.mapDirectory() == null) {
            return;
        }
        // The path contains the name, thus no other file of the directory is available.
        registry.addResourceHandler("/" + NAME)
                .addResourceLocations(settings.mapDirectory().toAbsolutePath().toUri().toString().replaceAll("/*$", "/"))
                .setCacheControl(CacheControl.noCache())
                .setEtagGenerator(MapFiles::versionOf);
    }

    /** The browser reads the file again from its start if this value changes. */
    private static String versionOf(Resource file) {
        try {
            return "\"" + Long.toHexString(file.lastModified()) + "-" + Long.toHexString(file.contentLength()) + "\"";
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
