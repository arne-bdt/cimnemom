package io.github.arnebdt.cimnemom.nmm.workflow;

import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.model.WorkflowTexts;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

/**
 * The workflows from files that each dataset shows next to its own ones. This class does not examine them, because an incorrect file must not
 * stop the service.
 */
// [impl->dsn~supplied-workflows~1]
@Component
class SuppliedWorkflows {

    static final String SETTING = "nmm.engine.supplied-workflows";
    private static final String END = ".json";

    private final Map<String, WorkflowTexts.Text> texts;

    /** @throws IllegalArgumentException if the folder does not exist. An operator would not notice an error in its name. */
    SuppliedWorkflows(NmmSettings settings) throws IOException {
        var folder = settings.engine().suppliedWorkflows().strip();
        texts = folder.isEmpty() ? Map.of() : read(folder.endsWith("/") ? folder : folder + "/");
    }

    private static Map<String, WorkflowTexts.Text> read(String folder) throws IOException {
        var files = new PathMatchingResourcePatternResolver();
        if (!files.getResource(folder).exists()) {
            throw new IllegalArgumentException("The folder " + folder + " of the setting " + SETTING + " does not exist. An empty value switches the supplied workflows off.");
        }
        var result = new TreeMap<String, WorkflowTexts.Text>();
        for (var file : files.getResources(folder + "*" + END)) {
            result.put(name(file), new WorkflowTexts.Text(file.getContentAsString(StandardCharsets.UTF_8), ""));
        }
        return result;
    }

    private static String name(Resource file) {
        var name = file.getFilename();
        return name == null ? "" : name.substring(0, name.length() - END.length());
    }

    /** The names and the texts. A text from a file has no version. */
    Map<String, WorkflowTexts.Text> texts() {
        return texts;
    }
}
