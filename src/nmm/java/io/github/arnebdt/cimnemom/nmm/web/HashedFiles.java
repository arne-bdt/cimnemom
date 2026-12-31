package io.github.arnebdt.cimnemom.nmm.web;

import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import org.springframework.boot.autoconfigure.web.WebProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Lets the browser keep the scripts and the styles of the web interface.
 *
 * <p>The build adds a hash of the content to their names, for example index-1a2b3c4d.js. Thus such a file never changes. The page itself has no hash, and
 * the browser always asks for its newest version.
 */
// [impl->dsn~ui-delivery~3]
@Configuration
class HashedFiles implements WebMvcConfigurer {

    private final NmmSettings settings;
    private final WebProperties web;

    HashedFiles(NmmSettings settings, WebProperties web) {
        this.settings = settings;
        this.web = web;
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/*-????????.js", "/*-????????.css")
                .addResourceLocations(web.getResources().getStaticLocations())
                .setUseLastModified(false)
                .setCacheControl(CacheControl.maxAge(settings.fileCacheTime()).immutable());
    }
}
