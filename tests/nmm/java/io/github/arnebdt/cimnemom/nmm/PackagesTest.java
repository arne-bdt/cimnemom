package io.github.arnebdt.cimnemom.nmm;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** The packages have layers. A package uses only the packages that this list permits, thus there is no circle. */
class PackagesTest {

    private static final Path SOURCES = Path.of("src/nmm/java/io/github/arnebdt/cimnemom/nmm");
    private static final Pattern USE = Pattern.compile("io\\.github\\.arnebdt\\.cimnemom\\.nmm\\.([a-z]+)\\.");

    /** Each package comes after the packages that it uses. */
    private static final Map<String, List<String>> PERMITTED = Map.ofEntries(
            Map.entry("config", List.of()),
            Map.entry("model", List.of()),
            Map.entry("settings", List.of()),
            Map.entry("store", List.of("config")),
            Map.entry("register", List.of("model")),
            Map.entry("saving", List.of("register", "store")),
            Map.entry("access", List.of("config", "model", "store")),
            Map.entry("cache", List.of("config", "model", "store")),
            Map.entry("calculation", List.of("access", "config", "saving", "store")),
            Map.entry("context", List.of("access", "cache", "config", "model", "register", "store")),
            Map.entry("validation", List.of("access", "cache", "config", "context", "model", "store")),
            Map.entry("change", List.of("access", "cache", "context", "model", "register", "saving", "store", "validation")),
            Map.entry("study", List.of("access", "cache", "calculation", "change", "config", "context", "model", "register", "saving", "store", "validation")),
            Map.entry("workflow", List.of("access", "calculation", "change", "config", "context", "model", "register", "saving", "store", "study", "validation")),
            Map.entry("project", List.of("access", "cache", "change", "config", "context", "model", "register", "saving", "store", "validation")),
            Map.entry("move", List.of("access", "cache", "change", "config", "context", "model", "project", "store")),
            Map.entry("delivery", List.of("access", "config", "model")),
            Map.entry("exchange", List.of("access", "cache", "change", "context", "model", "register", "saving", "store")),
            Map.entry("web", List.of("access", "cache", "calculation", "change", "config", "context", "delivery", "exchange", "model", "move", "project", "register", "saving", "settings", "store", "study", "validation", "workflow")));

    @Test
    void eachPackageUsesOnlyTheLayersBelow() throws IOException {
        var problems = new ArrayList<String>();
        try (var packages = Files.list(SOURCES)) {
            for (var directory : packages.filter(Files::isDirectory).toList()) {
                var name = directory.getFileName().toString();
                assertThat(PERMITTED).as("The package %s is not in the list.", name).containsKey(name);
                try (var files = Files.list(directory)) {
                    for (var file : files.toList()) {
                        USE.matcher(Files.readString(file)).results().map(match -> match.group(1)).distinct()
                                .filter(used -> !used.equals(name) && !PERMITTED.get(name).contains(used))
                                .forEach(used -> problems.add(name + "/" + file.getFileName() + " uses " + used));
                    }
                }
            }
        }
        assertThat(problems).isEmpty();
    }

    /** Only one class decides the type of a dataset. The other classes read or write the period of a study. */
    // [utest->dsn~dataset-types~4]
    @Test
    void onlyOneClassDecidesTheTypeOfADataset() throws IOException {
        try (var files = Files.walk(SOURCES)) {
            var users = new ArrayList<String>();
            for (var file : files.filter(Files::isRegularFile).toList()) {
                if (Files.readString(file).contains("Study.GRAPH")) {
                    users.add(file.getFileName().toString());
                }
            }
            assertThat(users).containsExactlyInAnyOrder("DatasetTypes.java", "StudyCopy.java", "ModelExport.java", "ModelImport.java", "OperatingSource.java", "StepData.java", "Studies.java");
        }
    }

    /** The engine must stay replaceable. Thus its parts with the state know no task, no store and no module. */
    @Test
    void theWorkflowEngineKnowsNoTask() throws IOException {
        for (var name : List.of("Progress", "Runs", "RunLog", "Worker", "Report", "Work")) {
            var text = Files.readString(SOURCES.resolve("workflow").resolve(name + ".java"));
            assertThat(USE.matcher(text).results().map(match -> match.group(1)).filter(used -> !used.equals("workflow"))).as(name).isEmpty();
            assertThat(text).as(name).doesNotContain("CopyTask", "ValidateTask", "ModuleTask", "SavedCommits");
        }
    }
}
