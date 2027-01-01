package io.github.arnebdt.cimnemom.core.server;

import io.github.arnebdt.cimnemom.core.api.Check;
import io.github.arnebdt.cimnemom.core.api.Component;
import io.github.arnebdt.cimnemom.core.api.Grids;
import io.github.arnebdt.cimnemom.core.api.Host;
import io.github.arnebdt.cimnemom.core.api.Job;
import io.github.arnebdt.cimnemom.core.api.Route;
import io.github.arnebdt.cimnemom.core.grid.GridSystem;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.TreeMap;
import javax.sql.DataSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Finds and starts the components. Each folder is one component: its JAR files, or target/classes directly after a build. A failure stops only its component. */
@org.springframework.stereotype.Component
class Components implements AutoCloseable {

    /** @param texts the sentences for the codes of its findings, for each language. The file texts.json of the component contains them */
    record Line(String name, JsonNode texts) {
    }

    private static final System.Logger LOG = System.getLogger(Components.class.getName());
    private final GridSystem system;
    private final JsonMapper json;
    private final List<Line> lines = new ArrayList<>();
    private final List<URLClassLoader> loaders = new ArrayList<>();

    Components(GridSystem system, JsonMapper json, Options options) throws IOException {
        this.system = system;
        this.json = json;
        var all = Path.of(options.components());
        if (Files.isDirectory(all)) {
            try (var folders = Files.list(all)) {
                folders.filter(Files::isDirectory).sorted().forEach(this::start);
            }
        }
    }

    List<Line> lines() {
        return lines;
    }

    private void start(Path folder) {
        try {
            var files = new ArrayList<URL>();
            try (var jars = Files.newDirectoryStream(folder, "*.jar")) {
                for (var jar : jars) {
                    files.add(jar.toUri().toURL());
                }
            }
            if (Files.isDirectory(folder.resolve("target/classes"))) {
                files.add(folder.resolve("target/classes").toUri().toURL());
            }
            var loader = new URLClassLoader(files.toArray(URL[]::new), new SharedClasses());
            loaders.add(loader);
            for (var component : ServiceLoader.load(Component.class, loader)) {
                component.start(new ComponentHost(component.name(), folder));
                lines.add(new Line(component.name(), texts(loader)));
                LOG.log(System.Logger.Level.INFO, "Component " + component.name());
            }
        } catch (Exception | LinkageError | ServiceConfigurationError e) {
            LOG.log(System.Logger.Level.ERROR, "The component in " + folder + " does not start", e);
        }
    }

    private JsonNode texts(ClassLoader loader) throws IOException {
        try (var in = loader.getResourceAsStream("texts.json")) {
            return in == null ? json.createObjectNode() : json.readTree(in);
        }
    }

    @Override
    public void close() throws IOException {
        for (var loader : loaders) {
            loader.close();
        }
    }

    /** A component sees only Java, Jena and the interface for components. All other libraries are its own. */
    private static final class SharedClasses extends ClassLoader {

        private static final List<String> SHARED = List.of(Component.class.getPackageName() + ".", "org.apache.jena.");

        private SharedClasses() {
            super(ClassLoader.getPlatformClassLoader());
        }

        @Override
        protected Class<?> findClass(String name) throws ClassNotFoundException {
            if (SHARED.stream().anyMatch(name::startsWith)) {
                return Components.class.getClassLoader().loadClass(name);
            }
            throw new ClassNotFoundException(name);
        }
    }

    private final class ComponentHost implements Host {

        private final String name;
        private final Path folder;

        private ComponentHost(String name, Path folder) {
            this.name = name;
            this.folder = folder;
        }

        private static UnsupportedOperationException later() {
            return new UnsupportedOperationException("Part B of the trial adds this function");
        }

        @Override
        public Grids grids(String role) {
            return system.grids("component:" + name + "/" + role);
        }

        @Override
        public <I extends Record> void job(String kind, Class<I> input, Job<I> job) {
            throw later();
        }

        @Override
        public <I extends Record> void route(String path, Class<I> input, Route<I> route) {
            throw later();
        }

        @Override
        public void check(String check, Check examination) {
            system.checks().add(name + "/" + check, examination);
        }

        @Override
        public io.github.arnebdt.cimnemom.core.api.Files files() {
            return system.files("component:" + name);
        }

        @Override
        public DataSource tables() {
            throw later();
        }

        @Override
        public Map<String, String> settings() {
            var settings = new Properties();
            try (var in = Files.newBufferedReader(folder.resolve("settings.properties"), StandardCharsets.UTF_8)) {
                settings.load(in);
            } catch (IOException e) {
                throw new IllegalStateException("The component " + name + " has no file with settings", e);
            }
            var values = new TreeMap<String, String>();
            settings.stringPropertyNames().forEach(key -> values.put(key, settings.getProperty(key)));
            return values;
        }
    }
}
