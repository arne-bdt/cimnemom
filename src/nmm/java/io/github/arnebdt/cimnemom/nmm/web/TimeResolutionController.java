package io.github.arnebdt.cimnemom.nmm.web;

import io.github.arnebdt.cimnemom.nmm.access.Needs;
import io.github.arnebdt.cimnemom.nmm.access.Right;
import io.github.arnebdt.cimnemom.nmm.cache.SchemaCache;
import io.github.arnebdt.cimnemom.nmm.change.ModelChanges;
import io.github.arnebdt.cimnemom.nmm.model.TimeSlots;
import io.github.arnebdt.cimnemom.nmm.store.CommitOptions;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.store.Version;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import jakarta.servlet.http.HttpServletRequest;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** The time resolutions of a dataset. They have versions, the same as its models. */
// [impl->dsn~time-resolution-interface~3]
@RestController
class TimeResolutionController {

    /**
     * @param timeZone the time zone for the length of a day, or null for UTC
     * @param profiles the resolutions, by the short names of the profiles
     */
    record Settings(String timeZone, Map<String, String> profiles) {
    }

    private final StoreClient store;
    private final ModelChanges changes;
    private final SchemaCache schemas;

    TimeResolutionController(StoreClient store, ModelChanges changes, SchemaCache schemas) {
        this.store = store;
        this.changes = changes;
        this.schemas = schemas;
    }

    @Needs(Right.READ)
    @GetMapping("/{dataset}/time-resolutions")
    ResponseEntity<Settings> get(@PathVariable String dataset, HttpServletRequest request) {
        var commit = store.resolve(dataset, Version.of(request).selector());
        var slots = TimeSlots.of(store.graphOrEmpty(dataset, commit, TimeSlots.GRAPH));
        var profiles = new TreeMap<String, String>();
        slots.profiles().forEach((profile, resolution) -> profiles.put(profile, resolution.toString()));
        return ResponseEntity.ok().eTag("\"" + commit + "\"").body(new Settings(slots.zone().equals(ZoneOffset.UTC) ? "UTC" : slots.zone().getId(), profiles));
    }

    @Needs(Right.CONFIGURE)
    @PutMapping("/{dataset}/time-resolutions")
    ResponseEntity<Commit> put(@PathVariable String dataset, @RequestBody Settings settings, HttpServletRequest request) {
        if (settings.profiles() == null || settings.profiles().containsValue(null)) {
            throw new VersionException(Code.INVALID, "The member profiles with the resolutions is missing.");
        }
        var slots = TimeSlots.of("UTC".equals(settings.timeZone()) ? null : settings.timeZone(), settings.profiles());
        var version = Version.of(request);
        return Requests.response(dataset, ModelChanges.repeat(dataset, version.branch(), version.expected() != null, () -> {
            var state = version.start(store, dataset);
            var known = schemas.of(state).schemas();
            slots.profiles().keySet().stream().filter(profile -> !known.contains(profile)).findFirst().ifPresent(profile -> {
                throw known.missing("the profile " + profile);
            });
            var result = Changes.replace(state, TimeSlots.GRAPH, slots.graph());
            return result.isEmpty() ? new ModelChanges.Result(state.commit(), null)
                    : changes.commit(dataset, version.branch(), state.commit(), version.info("Set the time resolutions"), result, CommitOptions.NONE);
        }));
    }
}
