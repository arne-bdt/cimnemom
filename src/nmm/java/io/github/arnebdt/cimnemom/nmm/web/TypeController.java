package io.github.arnebdt.cimnemom.nmm.web;

import io.github.arnebdt.cimnemom.nmm.access.DatasetType;
import io.github.arnebdt.cimnemom.nmm.access.Needs;
import io.github.arnebdt.cimnemom.nmm.access.Right;
import io.github.arnebdt.cimnemom.nmm.change.ModelChanges;
import io.github.arnebdt.cimnemom.nmm.model.ProfileTypes;
import io.github.arnebdt.cimnemom.nmm.project.ProjectLog;
import io.github.arnebdt.cimnemom.nmm.store.RemoteState;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.store.Version;
import io.github.arnebdt.cimnemom.nmm.study.TypeChoices;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/** The type of a dataset, and the types of its profiles. */
// [impl->dsn~dataset-type-choice~2]
// [impl->dsn~profile-types~2]
@RestController
class TypeController {

    /** @param profiles the types, by the short names of the profiles */
    record Selected(Map<String, String> profiles) {
    }

    record Proposal(String type, String reason, boolean isFixed) {
    }

    /**
     * @param profiles  the types that an administrator confirmed
     * @param proposals the types that the service proposes, for each profile of the dataset
     */
    record Profiles(Map<String, String> profiles, Map<String, Proposal> proposals) {
    }

    private final StoreClient store;
    private final ModelChanges changes;
    private final TypeChoices choices;
    private final ProjectLog projects;

    TypeController(StoreClient store, ModelChanges changes, TypeChoices choices, ProjectLog projects) {
        this.store = store;
        this.changes = changes;
        this.choices = choices;
        this.projects = projects;
    }

    @Needs(Right.CONFIGURE)
    @GetMapping("/datasets/{name}/type")
    TypeChoices.State get(@PathVariable String name) {
        return choices.of(name, !projects.list(name).isEmpty());
    }

    @Needs(Right.CONFIGURE)
    @PutMapping("/datasets/{name}/type")
    ResponseEntity<Void> put(@PathVariable String name, @RequestBody JsonNode type) {
        choices.select(name, DatasetType.of(type.asString("")));
        return ResponseEntity.noContent().build();
    }

    @Needs(Right.READ)
    @GetMapping("/{dataset}/profile-types")
    ResponseEntity<Profiles> profiles(@PathVariable String dataset, HttpServletRequest request) {
        var state = new RemoteState(store, dataset, store.resolve(dataset, Version.of(request).selector()));
        var selected = new TreeMap<String, String>();
        choices.selected(state).profiles().forEach((profile, type) -> selected.put(profile, type.toString()));
        var proposals = new TreeMap<String, Proposal>();
        choices.proposals(state).forEach((profile, item) -> proposals.put(profile, new Proposal(item.type().toString(), item.reason(), item.isFixed())));
        return ResponseEntity.ok().eTag("\"" + state.commit() + "\"").body(new Profiles(selected, proposals));
    }

    /** Replace the types of all profiles. */
    @Needs(Right.CONFIGURE)
    @PutMapping("/{dataset}/profile-types")
    ResponseEntity<Commit> putProfiles(@PathVariable String dataset, @RequestBody Selected body, HttpServletRequest request) {
        if (body.profiles() == null || body.profiles().containsValue(null)) {
            throw new VersionException(Code.INVALID, "The member profiles with the types is missing.");
        }
        var wanted = ProfileTypes.of(body.profiles());
        return Requests.response(dataset, changes.edit(dataset, Version.of(request), "Set the types of the profiles", state -> choices.change(state, wanted)));
    }
}
