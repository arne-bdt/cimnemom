package io.github.arnebdt.cimnemom.nmm.web;

import io.github.arnebdt.cimnemom.nmm.access.DatasetTypes;
import io.github.arnebdt.cimnemom.nmm.access.Needs;
import io.github.arnebdt.cimnemom.nmm.access.Right;
import io.github.arnebdt.cimnemom.nmm.cache.SchemaCache;
import io.github.arnebdt.cimnemom.nmm.change.ModelChanges;
import io.github.arnebdt.cimnemom.nmm.model.AppliesTo;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.ProfileChoices.Choice;
import io.github.arnebdt.cimnemom.nmm.model.ProfileChoices;
import io.github.arnebdt.cimnemom.nmm.model.Schemas;
import io.github.arnebdt.cimnemom.nmm.store.RemoteState;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.store.Version;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** What the administrators decided about the profiles of a dataset. The decisions have versions, the same as the models. */
// [impl->dsn~profile-choices~1]
@RestController
class ProfileChoiceController {

    /**
     * @param title          the title of the schema, or null
     * @param inMasterData   true if the master data can contain the profile, or null if nobody decided
     * @param appliesTo      what one file applies to in a study, or null if nobody decided
     * @param isIndependent  true if the schema tells that the data of the profile has no time. Then a file always applies to the whole study.
     * @param isOnlyForBoundaries true if the profile is only for boundaries. They apply from their time until the next version.
     */
    record Profile(String title, Boolean inMasterData, String appliesTo, boolean isIndependent, boolean isOnlyForBoundaries) {
    }

    /** @param timeZone the time zone for the length of a day */
    record Profiles(String timeZone, Map<String, Profile> profiles) {
    }

    /** New values for one profile. A value that is null does not change. */
    record Decision(Boolean inMasterData, String appliesTo) {
    }

    /** The new values. A profile without an entry does not change. */
    record Decisions(String timeZone, Map<String, Decision> profiles) {
    }

    private final StoreClient store;
    private final ModelChanges changes;
    private final SchemaCache schemas;
    private final DatasetTypes types;

    ProfileChoiceController(StoreClient store, ModelChanges changes, SchemaCache schemas, DatasetTypes types) {
        this.store = store;
        this.changes = changes;
        this.schemas = schemas;
        this.types = types;
    }

    @Needs(Right.READ)
    @GetMapping("/{dataset}/profile-choices")
    ResponseEntity<Profiles> get(@PathVariable String dataset, HttpServletRequest request) {
        var state = new RemoteState(store, dataset, store.resolve(dataset, Version.of(request).selector()));
        var choices = ProfileChoices.of(state.graph(ProfileChoices.GRAPH));
        var profiles = new TreeMap<String, Profile>();
        schemas.of(state).schemas().list().stream().filter(info -> !info.isHeader()).forEach(info -> profiles.put(info.name(), new Profile(info.title(), choices.inMasterData(info.name()),
                Objects.toString(choices.appliesTo(info.name()), null), info.isIndependent(), Part.isOnlyForBoundaries(info.name()))));
        return ResponseEntity.ok().eTag("\"" + state.commit() + "\"").body(new Profiles(choices.zone().equals(ProfileChoices.NONE.zone()) ? "UTC" : choices.zone().getId(), profiles));
    }

    /** Change only the named profiles. Thus two administrators can decide different profiles at the same time. */
    @Needs(Right.CONFIGURE)
    @PatchMapping("/{dataset}/profile-choices")
    ResponseEntity<Commit> change(@PathVariable String dataset, @RequestBody Decisions body, HttpServletRequest request) {
        if (body.profiles() != null && body.profiles().containsValue(null)) {
            throw new VersionException(Code.INVALID, "A profile must have the member inMasterData, appliesTo or both.");
        }
        boolean isStudy = types.isStudy(dataset);
        return Requests.response(dataset, changes.edit(dataset, Version.of(request), "Decide about the profiles", state -> {
            var before = ProfileChoices.of(state.graph(ProfileChoices.GRAPH));
            var known = schemas.of(state).schemas();
            var profiles = new TreeMap<>(before.profiles());
            Objects.requireNonNullElse(body.profiles(), Map.<String, Decision>of()).forEach((profile, decision) -> profiles.put(profile, decided(profile, decision, before.profiles().get(profile), known, isStudy)));
            return Changes.replace(state, ProfileChoices.GRAPH, new ProfileChoices(body.timeZone() == null ? before.zone() : ProfileChoices.zone(body.timeZone()), profiles).graph());
        }));
    }

    private static Choice decided(String profile, Decision decision, Choice before, Schemas known, boolean isStudy) {
        if (!known.contains(profile)) {
            throw known.missing("the profile " + profile);
        }
        var appliesTo = decision.appliesTo() != null ? AppliesTo.of(decision.appliesTo()) : before != null ? before.appliesTo() : known.isIndependent(profile) ? AppliesTo.WHOLE_STUDY : null;
        if (known.isIndependent(profile) && appliesTo != AppliesTo.WHOLE_STUDY) {
            throw new VersionException(Code.INVALID, "The schema of the profile " + profile + " tells that its data has no time. Thus one file always applies to the whole study.");
        }
        if (isStudy && decision.inMasterData() != null) {
            throw new VersionException(Code.INVALID, "A study contains all profiles. Decide in the master data if it contains the profile " + profile + ".");
        }
        var inMasterData = decision.inMasterData() != null || before == null ? decision.inMasterData() : before.inMasterData();
        if (appliesTo == null || !isStudy && inMasterData == null) {
            throw new VersionException(Code.INVALID, "The decision about the profile " + profile + " is not complete. Tell " + (isStudy ? "" : "if it is in the master data, and ") + "what one file applies to in a study.");
        }
        return new Choice(inMasterData, appliesTo);
    }
}
