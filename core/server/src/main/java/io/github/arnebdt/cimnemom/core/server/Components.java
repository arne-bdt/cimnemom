package io.github.arnebdt.cimnemom.core.server;

import io.github.arnebdt.cimnemom.core.api.Check;
import io.github.arnebdt.cimnemom.core.api.Component;
import io.github.arnebdt.cimnemom.core.api.Grids;
import io.github.arnebdt.cimnemom.core.api.Host;
import io.github.arnebdt.cimnemom.core.api.Route;
import io.github.arnebdt.cimnemom.core.grid.GridSystem;
import io.github.arnebdt.cimnemom.core.grid.Problem;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.ServiceLoader;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import tools.jackson.databind.DatabindException;
import tools.jackson.databind.DeserializationFeature;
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

    /** What a component registers during its start. The system gets it only after a successful start. */
    private record Started(Line line, byte[] page, Map<String, Check> checks, Map<String, Address<?>> addresses) implements Host {

        @Override
        public <I extends Record> void route(String path, Class<I> input, Route<I> route) {
            addresses.put(path, new Address<>(input, route));
        }

        @Override
        public void check(String name, Check check) {
            checks.put(name, check);
        }
    }

    private static final System.Logger LOG = System.getLogger(Components.class.getName());
    private final GridSystem system;
    private final JsonMapper json;
    private final Duration limit;
    private final List<Line> lines = new ArrayList<>();
    private final Map<String, byte[]> pages = new HashMap<>();
    private final Map<String, Address<?>> addresses = new HashMap<>();
    private final List<URLClassLoader> loaders = new ArrayList<>();

    Components(GridSystem system, JsonMapper json, Options options) throws IOException {
        this.system = system;
        this.json = json.rebuild().enable(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES, DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES).build();
        this.limit = options.check().time();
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
        // The code of a component can be slow or wrong. It must not stop the server.
        var thread = Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().name("start-", 0).factory());
        try {
            var loader = new URLClassLoader(files(folder), new SharedClasses());
            loaders.add(loader);
            var started = thread.submit(() -> start(loader)).get(limit.toMillis(), TimeUnit.MILLISECONDS);
            if (started == null) {
                return; // The folder contains no component.
            }
            var name = started.line().name();
            lines.add(started.line());
            if (started.page() != null) {
                pages.put(name, started.page());
            }
            started.addresses().forEach((path, address) -> addresses.put(name + "/" + path, address));
            started.checks().forEach((check, code) -> system.checks().add(name + "/" + check, code));
            LOG.log(System.Logger.Level.INFO, "Component " + name);
        } catch (IOException | ExecutionException | TimeoutException e) {
            LOG.log(System.Logger.Level.ERROR, "The component in " + folder + " does not start", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            thread.shutdownNow();
        }
    }

    private static URL[] files(Path folder) throws IOException {
        var files = new ArrayList<URL>();
        try (var jars = Files.newDirectoryStream(folder, "*.jar")) {
            for (var jar : jars) {
                files.add(jar.toUri().toURL());
            }
        }
        if (Files.isDirectory(folder.resolve("target/classes"))) {
            files.add(folder.resolve("target/classes").toUri().toURL());
        }
        return files.toArray(URL[]::new);
    }

    private Started start(ClassLoader loader) throws IOException {
        var component = ServiceLoader.load(Component.class, loader).findFirst().orElse(null);
        if (component == null) {
            return null;
        }
        var page = resource(loader, "ui.js");
        var texts = resource(loader, "texts.json");
        var started = new Started(new Line(component.name(), texts == null ? json.createObjectNode() : json.readTree(texts), page != null), page, new HashMap<>(), new HashMap<>());
        component.start(started);
        return started;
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
}
