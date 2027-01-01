package io.github.arnebdt.cimnemom.core.server;

import static java.util.stream.Collectors.toCollection;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.constantpool.Utf8Entry;
import java.lang.constant.ClassDesc;
import java.lang.reflect.AccessFlag;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

/** This list is the only place that tells which module can use what. The test examines the poms and the compiled classes. */
class DependenciesTest {

    private static final Path ROOT = Path.of("../..");
    private static final String OWN = "io.github.arnebdt.cimnemom.";

    /** For each module of the core: its modules, and the packages of its libraries. Java without HTTP and without SQL is always permitted. */
    private static final Map<String, Set<String>> CORE = Map.of(
            "api", Set.of("org.apache.jena.", "javax.sql."),
            "store", Set.of("org.apache.jena.", "eu.neverblink.jelly.", "org.postgresql.", "java.sql.", "javax.sql."),
            "grid", Set.of(OWN + "core.api.", OWN + "core.store.", "org.apache.jena.", "java.sql.", "javax.sql."),
            // It reads large files directly into the form of the store, and has no other way to the store.
            "exchange", Set.of(OWN + "core.api.", OWN + "core.grid.", OWN + "core.store.GraphPacker", "org.apache.jena.", "java.sql.", "de.soptim.opencgmes."),
            "server", Set.of(OWN + "core.api.", OWN + "core.grid.", OWN + "core.exchange.", "org.springframework.", "org.apache.jena.",
                    "java.net.http.", "java.sql.", "javax.sql.", "jakarta.", "tools.jackson.", "com.fasterxml.jackson.annotation.", "com.zaxxer.hikari."));

    private static final List<String> RESTRICTED_JAVA = List.of("java.net.http.", "java.sql.", "javax.sql.");

    /** A name of a class in a descriptor or a signature */
    private static final Pattern IN_DESCRIPTOR = Pattern.compile("L([\\w/$]+)[;<]");

    @Test
    void theListContainsEachModuleOfTheCore() throws Exception {
        assertThat(modules("core/")).isEqualTo(new TreeSet<>(CORE.keySet()));
    }

    @Test
    void thePomsOfTheCoreNameOnlyPermittedModules() throws Exception {
        for (var module : CORE.keySet()) {
            var permitted = new TreeSet<String>();
            CORE.keySet().stream().filter(other -> CORE.get(module).contains(OWN + "core." + other + ".")).forEach(other -> permitted.add("cimnemom-core-" + other));
            assertThat(permitted).as(module).containsAll(ownArtifacts(pom("core/" + module), false));
        }
    }

    /** Maven gives a component only the classes of the modules in its pom. Thus, its classes need no examination here. */
    @Test
    void aComponentUsesOnlyTheInterface() throws Exception {
        for (var component : modules("components/")) {
            assertThat(Set.of("cimnemom-core-api")).as(component).containsAll(ownArtifacts(pom("components/" + component), false));
            assertThat(Set.of("cimnemom-core-api", "cimnemom-core-grid", "cimnemom-core-server")).as("tests of " + component).containsAll(ownArtifacts(pom("components/" + component), true));
        }
    }

    /** A module also sees the dependencies of its dependencies, so the poms are not sufficient. */
    @Test
    void theClassesOfTheCoreUseOnlyPermittedPackages() throws IOException {
        for (var module : CORE.keySet()) {
            var classes = ROOT.resolve("core").resolve(module).resolve("target/classes");
            if (!Files.exists(classes)) {
                continue; // A module without a class has no folder.
            }
            try (var files = Files.walk(classes)) {
                for (var file : files.filter(path -> path.toString().endsWith(".class")).toList()) {
                    assertThat(forbidden(module, Files.readAllBytes(file))).as(file.toString()).isEmpty();
                }
            }
        }
    }

    @Test
    void theTestFindsAForbiddenClass() {
        var store = ClassDesc.of(OWN + "core.store.Any");
        var http = ClassDesc.of("java.net.http.HttpClient");
        var bytes = ClassFile.of().build(ClassDesc.of(OWN + "core.server.Wrong"),
                type -> type.withSuperclass(store).withField("field", http, field -> field.withFlags(AccessFlag.PRIVATE)));
        assertThat(forbidden("server", bytes)).containsExactly(OWN + "core.store.Any");
        assertThat(forbidden("grid", bytes)).containsExactly(OWN + "core.server.Wrong", "java.net.http.HttpClient");
        assertThat(forbidden("store", bytes)).containsExactly(OWN + "core.server.Wrong", "java.net.http.HttpClient");
    }

    /** The used classes that the module cannot use */
    private static Set<String> forbidden(String module, byte[] bytes) {
        var used = new TreeSet<String>();
        for (var entry : ClassFile.of().parse(bytes).constantPool()) {
            if (entry instanceof ClassEntry type && !type.asInternalName().startsWith("[")) {
                used.add(type.asInternalName().replace('/', '.'));
            } else if (entry instanceof Utf8Entry text) {
                IN_DESCRIPTOR.matcher(text.stringValue()).results().forEach(found -> used.add(found.group(1).replace('/', '.')));
            }
        }
        used.removeIf(name -> name.startsWith(OWN + "core." + module + ".") || CORE.get(module).stream().anyMatch(name::startsWith)
                || (name.startsWith("java") && RESTRICTED_JAVA.stream().noneMatch(name::startsWith)));
        return used;
    }

    /** The names of the modules in the main pom that are in this folder */
    private static Set<String> modules(String folder) throws Exception {
        return texts(pom("."), "module").stream().filter(name -> name.startsWith(folder)).map(name -> name.substring(folder.length()))
                .collect(toCollection(TreeSet::new));
    }

    private static Set<String> ownArtifacts(Document pom, boolean inTests) {
        var found = new TreeSet<String>();
        var dependencies = pom.getElementsByTagName("dependency");
        for (int i = 0; i < dependencies.getLength(); i++) {
            var dependency = (Element) dependencies.item(i);
            var name = dependency.getElementsByTagName("artifactId").item(0).getTextContent();
            var scope = dependency.getElementsByTagName("scope").item(0);
            if (name.startsWith("cimnemom-") && inTests == (scope != null && "test".equals(scope.getTextContent()))) {
                found.add(name);
            }
        }
        return found;
    }

    private static List<String> texts(Document pom, String tag) {
        var found = new ArrayList<String>();
        var elements = pom.getElementsByTagName(tag);
        for (int i = 0; i < elements.getLength(); i++) {
            found.add(elements.item(i).getTextContent());
        }
        return found;
    }

    private static Document pom(String folder) throws Exception {
        return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(ROOT.resolve(folder).resolve("pom.xml").toFile());
    }
}
