package io.github.arnebdt.cimnemom.core.server;

import io.github.arnebdt.cimnemom.core.api.Check;
import io.github.arnebdt.cimnemom.core.api.Component;
import io.github.arnebdt.cimnemom.core.api.Grids;
import io.github.arnebdt.cimnemom.core.api.Host;
import io.github.arnebdt.cimnemom.core.api.Job;
import io.github.arnebdt.cimnemom.core.api.Route;
import io.github.arnebdt.cimnemom.core.grid.GridSystem;
import io.github.arnebdt.cimnemom.core.grid.Problem;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.TreeMap;
import javax.sql.DataSource;
import tools.jackson.databind.DatabindException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.exc.UnrecognizedPropertyException;
import tools.jackson.databind.json.JsonMapper;

/** Finds and starts the components. Each folder is one component: its JAR files, or target/classes directly after a build. A failure stops only its component. */
@org.springframework.stereotype.Component
class Components implements AutoCloseable {

    /**
     * @param texts the sentences for the codes of its findings, for each language. The file texts.json of the component contains them
     * @param pages the component has the file ui.js, which adds its part to the pages
     */
    record Line(String name, JsonNode texts, boolean pages) {
    }

    private record Address<I extends Record>(Class<I> input, Route<I> route) {
    }

    private static final System.Logger LOG = System.getLogger(Components.class.getName());
    private final GridSystem system;
    private final JsonMapper json;
    private final List<Line> lines = new ArrayList<>();
    private final Map<String, byte[]> pages = new HashMap<>();
    private final Map<String, Address<?>> addresses = new HashMap<>();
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

    byte[] page(String component) {
        return Optional.ofNullable(pages.get(component)).orElseThrow();
    }

    /** @param input the parameters of the request, which become the fields of the record */
    Record answer(String address, Map<String, String> input, Grids grids) throws Exception {
        return answer(Optional.ofNullable(addresses.get(address)).orElseThrow(), input, grids);
    }

    private <I extends Record> Record answer(Address<I> address, Map<String, String> input, Grids grids) throws Exception {
        I fields;
        try {
            fields = json.convertValue(input, address.input());
        } catch (UnrecognizedPropertyException e) {
            throw new Problem("unknown-parameter", Map.of("name", e.getPropertyName()));
        } catch (DatabindException e) {
            throw new Problem("wrong-request", Map.of("field", e.getPath().isEmpty() ? "" : e.getPath().getFirst().getPropertyName()));
        }
        return address.route().answer(fields, grids);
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
                var page = resource(loader, "ui.js");
                if (page != null) {
                    pages.put(component.name(), page);
                }
                var texts = resource(loader, "texts.json");
                lines.add(new Line(component.name(), texts == null ? json.createObjectNode() : json.readTree(texts), page != null));
                LOG.log(System.Logger.Level.INFO, "Component " + component.name());
            }
        } catch (IOException | RuntimeException | LinkageError | ServiceConfigurationError e) {
            LOG.log(System.Logger.Level.ERROR, "The component in " + folder + " does not start", e);
        }
    }

    private static byte[] resource(ClassLoader loader, String name) throws IOException {
        try (var in = loader.getResourceAsStream(name)) {
            return in == null ? null : in.readAllBytes();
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
            addresses.put(name + "/" + path, new Address<>(input, route));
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
