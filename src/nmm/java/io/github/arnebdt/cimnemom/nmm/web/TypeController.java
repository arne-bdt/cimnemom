package io.github.arnebdt.cimnemom.nmm.web;

import io.github.arnebdt.cimnemom.nmm.access.Needs;
import io.github.arnebdt.cimnemom.nmm.access.Right;
import io.github.arnebdt.cimnemom.nmm.change.ModelChanges;
import io.github.arnebdt.cimnemom.nmm.model.ProfileTypes;
import io.github.arnebdt.cimnemom.nmm.store.RemoteState;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.store.Version;
import io.github.arnebdt.cimnemom.nmm.study.TypeChoices;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** The types of the profiles of a dataset. */
// [impl->dsn~profile-types~5]
@RestController
class TypeController {

    /** @param profiles the types, by the short names of the profiles */
    record Selected(Map<String, String> profiles) {
    }

    /**
     * @param proposal the type that the service proposes
     * @param reason   the reason for the proposal
     * @param isFixed  true if no other type is possible
     */
    record Profile(String type, String proposal, String reason, boolean isFixed) {
    }

    record Profiles(Map<String, Profile> profiles) {
    }

    private final StoreClient store;
    private final ModelChanges changes;
    private final TypeChoices choices;

    TypeController(StoreClient store, ModelChanges changes, TypeChoices choices) {
        this.store = store;
        this.changes = changes;
        this.choices = choices;
    }

    @Needs(Right.READ)
    @GetMapping("/{dataset}/profile-types")
    ResponseEntity<Profiles> profiles(@PathVariable String dataset, HttpServletRequest request) {
        var state = new RemoteState(store, dataset, store.resolve(dataset, Version.of(request).selector()));
        var types = TypeChoices.types(state);
        var profiles = new TreeMap<String, Profile>();
        choices.proposals(state).forEach((profile, item) -> profiles.put(profile, new Profile(Objects.toString(types.of(profile), null), item.type().toString(), item.reason(), item.isFixed())));
        return ResponseEntity.ok().eTag("\"" + state.commit() + "\"").body(new Profiles(profiles));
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
