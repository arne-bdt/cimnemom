package io.github.arnebdt.cimnemom.nmm.workflow;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.arnebdt.cimnemom.nmm.change.ModelChanges;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.model.WorkflowTexts;
import io.github.arnebdt.cimnemom.nmm.store.CommitOptions;
import io.github.arnebdt.cimnemom.nmm.store.RemoteState;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.store.Version;
import io.github.arnebdt.cimnemom.nmm.workflow.Definition.Problem;
import io.github.arnebdt.cimnemom.nmm.workflow.Definition.ProblemsException;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.StringNode;

/** The workflows of the datasets. They are always in the branch "main". */
// [impl->dsn~workflow-definitions~1]
@Component
public class Definitions {

    private static final int MAX_WORKFLOWS = 100;

    /**
     * One workflow for a client.
     *
     * @param definition the JSON object. If somebody saved an incorrect text with a different function, it is a text.
     * @param problems   why the service cannot start it, or null
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Item(String name, JsonNode definition, List<Problem> problems) {
    }

    /** @param type the type of the dataset. A workflow for the other type cannot start here. */
    public record Overview(UUID commit, DatasetType type, List<Item> workflows) {
    }

    private final StoreClient store;
    private final ModelChanges changes;
    private final Set<String> modules;

    Definitions(StoreClient store, ModelChanges changes, NmmSettings settings) {
        this.store = store;
        this.changes = changes;
        this.modules = settings.modules().keySet();
        for (var name : Definition.RESERVED) {
            if (modules.contains(name)) {
                // A workflow could not tell the difference between this module and the engine.
                throw new IllegalArgumentException("A module cannot have the name " + name + ". Change the setting nmm.modules." + name + ".");
            }
        }
    }

    public Overview list(String dataset) {
        var commit = store.head(dataset, Selector.MAIN);
        return new Overview(commit, DatasetType.of(store, dataset), texts(dataset, commit).texts().entrySet().stream().map(entry -> {
            try {
                var json = JsonMapper.shared().readTree(entry.getValue());
                return new Item(entry.getKey(), json, problems(entry.getKey(), json));
            } catch (JacksonException e) {
                return new Item(entry.getKey(), StringNode.valueOf(entry.getValue()), List.of(new Problem(null, "The text is not JSON.")));
            }
        }).toList());
    }

    private WorkflowTexts texts(String dataset, UUID commit) {
        return WorkflowTexts.of(store.graphOrEmpty(dataset, commit, WorkflowTexts.GRAPH));
    }

    private List<Problem> problems(String name, JsonNode json) {
        try {
            read(name, json);
            return null;
        } catch (ProblemsException e) {
            return e.problems();
        }
    }

    private Definition read(String name, JsonNode json) {
        var definition = Definition.of(json, modules);
        if (!definition.name().equals(name)) {
            throw new ProblemsException(List.of(new Problem(null, "The definition has the name " + definition.name() + ", but the address has the name " + name + ".")));
        }
        return definition;
    }

    /** One workflow for a start. */
    Definition get(String dataset, UUID commit, String name) {
        var text = name == null ? null : texts(dataset, commit).texts().get(name);
        if (text == null) {
            throw new VersionException(Code.NOT_FOUND, "The branch main of the dataset " + dataset + " has no workflow " + name + ".");
        }
        try {
            return read(name, JsonMapper.shared().readTree(text));
        } catch (JacksonException e) {
            throw new VersionException(Code.INVALID, "The definition of the workflow " + name + " is not JSON.");
        }
    }

    /** @param json the new definition, or null to delete it */
    public ModelChanges.Result save(String dataset, String name, JsonNode json, Version version) {
        if (!Selector.MAIN.equals(version.branch())) {
            throw new VersionException(Code.INVALID, "The workflows are only in the branch main.");
        }
        if (json != null) {
            read(name, json);
        }
        return ModelChanges.repeat(dataset, version.expected() != null, () -> {
            var state = version.start(store, dataset);
            var texts = new TreeMap<>(WorkflowTexts.of(state.graph(WorkflowTexts.GRAPH)).texts());
            if (json == null) {
                if (texts.remove(name) == null) {
                    throw new VersionException(Code.NOT_FOUND, "The dataset " + dataset + " has no workflow " + name + ".");
                }
            } else {
                texts.put(name, json.toString());
            }
            if (texts.size() > MAX_WORKFLOWS) {
                throw new VersionException(Code.INVALID, "A dataset can have a maximum of " + MAX_WORKFLOWS + " workflows.");
            }
            var result = change(state, texts);
            return result.isEmpty() ? new ModelChanges.Result(state.commit(), null) : changes.commit(dataset, Selector.MAIN, state.commit(),
                    version.info((json == null ? "Delete" : "Save") + " the workflow " + name), result, CommitOptions.NONE);
        });
    }

    private static Changes change(RemoteState state, TreeMap<String, String> texts) {
        return Changes.replace(state, WorkflowTexts.GRAPH, new WorkflowTexts(texts).graph());
    }
}
