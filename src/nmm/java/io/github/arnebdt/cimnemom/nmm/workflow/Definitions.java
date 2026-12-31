package io.github.arnebdt.cimnemom.nmm.workflow;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.arnebdt.cimnemom.nmm.access.Grants;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.change.ModelChanges;
import io.github.arnebdt.cimnemom.nmm.config.EngineLimits;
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
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.StringNode;

/** The workflows of the datasets. They are always in the branch "main". The supplied ones come from files. */
// [impl->dsn~workflow-definitions~4]
// [impl->dsn~supplied-workflows~1]
@Component
public class Definitions {

    /**
     * One workflow for a client.
     *
     * @param definition the JSON object. If somebody saved an incorrect text with a different function, it is a text.
     * @param problems   why the service cannot start it, or null
     * @param isSupplied true if it comes from a file of the program or of the operator, and not from the dataset
     * @param access     the permissions of the workflow, or null without a login
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Item(String name, JsonNode definition, List<Problem> problems, boolean isSupplied, WorkflowRights.State access) {
    }

    /** A definition for a start, with the hash for its approval. */
    record Found(Definition definition, String hash) {
    }

    /** @param type the type of the dataset. A workflow for the other type cannot start here. */
    public record Overview(UUID commit, DatasetType type, List<Item> workflows) {
    }

    private static final Logger LOG = LoggerFactory.getLogger(Definitions.class);

    private final StoreClient store;
    private final ModelChanges changes;
    private final Set<String> modules;
    private final EngineLimits limits;
    private final Users users;
    private final WorkflowRights rights;
    private final SuppliedWorkflows supplied;
    private final Runs runs;

    Definitions(StoreClient store, ModelChanges changes, NmmSettings settings, Users users, WorkflowRights rights, SuppliedWorkflows supplied, Runs runs) {
        this.supplied = supplied;
        this.runs = runs;
        this.users = users;
        this.rights = rights;
        this.store = store;
        this.changes = changes;
        this.modules = settings.modules().keySet();
        this.limits = settings.engine();
        for (var name : Definition.RESERVED) {
            if (modules.contains(name)) {
                // A workflow could not tell the difference between this module and the engine.
                throw new IllegalArgumentException("A module cannot have the name " + name + ". Change the setting nmm.modules." + name + ".");
            }
        }
    }

    public Overview list(String dataset) {
        var commit = store.head(dataset, Selector.MAIN);
        var own = texts(dataset, commit).texts();
        var all = new TreeMap<>(supplied.texts());
        all.putAll(own);
        return new Overview(commit, DatasetType.of(store, dataset), all.entrySet().stream().map(entry -> item(dataset, entry.getKey(), entry.getValue(), !own.containsKey(entry.getKey()))).toList());
    }

    private Item item(String dataset, String name, WorkflowTexts.Text text, boolean isSupplied) {
        var hash = text.hash(name);
        try {
            var json = Definition.withPresentNames(JsonMapper.shared().readTree(text.definition()));
            try {
                var definition = withoutErrors(name, () -> read(name, json));
                // The pages propose a supplied workflow. Without a database, this would stop each new study.
                var problems = isSupplied && !runs.isAvailable() ? List.of(new Problem(null, Runs.WITHOUT_DATABASE)) : null;
                return new Item(name, json, problems, isSupplied, rights.state(dataset, name, hash, definition));
            } catch (ProblemsException e) {
                return new Item(name, json, e.problems(), isSupplied, rights.state(dataset, name, hash, null));
            }
        } catch (JacksonException e) {
            return new Item(name, StringNode.valueOf(text.definition()), List.of(new Problem(null, "The text is not JSON.")), isSupplied, rights.state(dataset, name, hash, null));
        }
    }

    private WorkflowTexts texts(String dataset, UUID commit) {
        return WorkflowTexts.of(store.graphOrEmpty(dataset, commit, WorkflowTexts.GRAPH));
    }

    /** An error of this program about one definition must not hide all the others. */
    static Definition withoutErrors(String name, Supplier<Definition> reading) {
        try {
            return reading.get();
        } catch (ProblemsException e) {
            throw e;
        } catch (RuntimeException e) {
            LOG.warn("The service cannot examine the workflow {}.", name, e);
            throw new ProblemsException(List.of(new Problem(null, "The service cannot examine this definition. See its log.")));
        }
    }

    private Definition read(String name, JsonNode json) {
        var definition = Definition.of(json, modules, limits);
        if (!definition.name().equals(name)) {
            throw new ProblemsException(List.of(new Problem(null, "name", "The definition has the name " + definition.name() + ", but the address has the name " + name + ".")));
        }
        return definition;
    }

    /** What a definition can contain. The names of the modules and their functions come from the modules. */
    // [impl->dsn~workflow-examination~1]
    public Definition.Options options(String dataset) {
        store.head(dataset, Selector.MAIN);
        return Definition.options(limits, supplied.texts().values().stream().flatMap(Definitions::jsonOf).toList());
    }

    /** The list of the workflows tells the problem of a file that is not JSON. */
    private static Stream<JsonNode> jsonOf(WorkflowTexts.Text text) {
        try {
            return Stream.of(JsonMapper.shared().readTree(text.definition()));
        } catch (JacksonException e) {
            return Stream.empty();
        }
    }

    /** All problems of a definition that nobody saved. The rules are the same as for {@link #save}. */
    // [impl->dsn~workflow-examination~1]
    public List<Problem> examine(String dataset, String name, JsonNode json) {
        store.head(dataset, Selector.MAIN);
        if (json == null || !json.isObject()) {
            throw new VersionException(Code.INVALID, "The definition must be a JSON object.");
        }
        try {
            withoutErrors(name, () -> read(name, Definition.withPresentNames(json)));
            return List.of();
        } catch (ProblemsException e) {
            return e.problems();
        }
    }

    /** One workflow for a start. The own one of the dataset comes first. */
    // [impl->dsn~supplied-workflows~1]
    Found get(String dataset, UUID commit, String name) {
        var own = name == null ? null : texts(dataset, commit).texts().get(name);
        var text = own != null || name == null ? own : supplied.texts().get(name);
        if (text == null) {
            throw new VersionException(Code.NOT_FOUND, "The branch main of the dataset " + dataset + " has no workflow " + name + ".");
        }
        try {
            return found(name, text);
        } catch (VersionException e) {
            if (own != null) {
                throw e;
            }
            // The request is correct, but the operator must change a file or a setting.
            throw new VersionException(Code.EXISTS, "The supplied workflow " + name + " cannot start with the present configuration of the server. " + e.getMessage());
        }
    }

    private Found found(String name, WorkflowTexts.Text text) {
        try {
            return new Found(read(name, JsonMapper.shared().readTree(text.definition())), text.hash(name));
        } catch (JacksonException e) {
            throw new VersionException(Code.INVALID, "The definition of the workflow " + name + " is not JSON.");
        }
    }

    /**
     * Permit a definition to use the permissions of its workflow.
     *
     * @param hash the hash of the definition that the administrator read. Somebody can change the definition at the same time.
     */
    // [impl->dsn~workflow-approval~2]
    public void approve(String dataset, String name, String hash) {
        var found = get(dataset, store.head(dataset, Selector.MAIN), name);
        if (!found.hash().equals(hash)) {
            throw new VersionException(Code.PRECONDITION_FAILED, "Somebody changed the definition. Read it again before the approval.");
        }
        if (rights.hasNoPermissions(dataset, name)) {
            throw new VersionException(Code.INVALID, "The workflow " + name + " has no permissions in this dataset. Add them first. Then you see what you approve.");
        }
        if (!users.isApproved(dataset, name, hash)) {
            users.approve(new Grants.Approval(dataset, name, hash));
        }
    }

    /** @param json the new definition, or null to delete it */
    public ModelChanges.Result save(String dataset, String name, JsonNode json, Version version) {
        var text = json == null ? null : Definition.withPresentNames(json).toString();
        if (!Selector.MAIN.equals(version.branch())) {
            throw new VersionException(Code.INVALID, "The workflows are only in the branch main.");
        }
        if (json != null) {
            read(name, json);
        }
        return ModelChanges.repeat(dataset, version.branch(), version.expected() != null, () -> {
            var state = version.start(store, dataset);
            var texts = new TreeMap<>(WorkflowTexts.of(state.graph(WorkflowTexts.GRAPH)).texts());
            if (json == null) {
                if (texts.remove(name) == null) {
                    if (supplied.texts().containsKey(name)) {
                        throw new VersionException(Code.EXISTS, "The workflow " + name + " comes from a file of the server, and not from this dataset. An operator can switch these workflows off with the setting "
                                + SuppliedWorkflows.SETTING + ".");
                    }
                    throw new VersionException(Code.NOT_FOUND, "The dataset " + dataset + " has no workflow " + name + ".");
                }
            } else {
                var old = texts.get(name);
                // The same text again is not a change.
                texts.put(name, old != null && isSame(old.definition(), text) ? old : WorkflowTexts.Text.of(text));
            }
            if (texts.size() > limits.maxWorkflows()) {
                throw new VersionException(Code.INVALID, "A dataset can have a maximum of " + limits.maxWorkflows() + " workflows. An administrator can increase the setting nmm.engine.max-workflows.");
            }
            var result = change(state, texts);
            return result.isEmpty() ? new ModelChanges.Result(state.commit(), null) : changes.commit(dataset, Selector.MAIN, state.commit(),
                    version.info((json == null ? "Delete" : "Save") + " the workflow " + name), result, CommitOptions.NONE);
        });
    }

    /** A client that saves the answer of this service again changes nothing, also if the stored text has the old words. */
    // [impl->dsn~study-names~1]
    private static boolean isSame(String old, String text) {
        try {
            return old.equals(text) || Definition.withPresentNames(JsonMapper.shared().readTree(old)).toString().equals(text);
        } catch (JacksonException e) {
            return false;
        }
    }

    private static Changes change(RemoteState state, TreeMap<String, WorkflowTexts.Text> texts) {
        return Changes.replace(state, WorkflowTexts.GRAPH, new WorkflowTexts(texts).graph());
    }
}
