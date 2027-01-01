package io.github.arnebdt.cimnemom.nmm.web;

import de.soptim.opencgmes.cimxml.graph.CimProfile;
import io.github.arnebdt.cimnemom.nmm.model.DatasetType;
import io.github.arnebdt.cimnemom.nmm.access.Needs;
import io.github.arnebdt.cimnemom.nmm.access.Right;
import io.github.arnebdt.cimnemom.nmm.cache.SchemaCache;
import io.github.arnebdt.cimnemom.nmm.change.ModelChanges.Result;
import io.github.arnebdt.cimnemom.nmm.change.ModelChanges;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.model.CimXml;
import io.github.arnebdt.cimnemom.nmm.model.ProfileChoices;
import io.github.arnebdt.cimnemom.nmm.model.Schemas;
import io.github.arnebdt.cimnemom.nmm.model.SuppliedProfile;
import io.github.arnebdt.cimnemom.nmm.study.Datasets;
import io.github.arnebdt.cimnemom.nmm.store.RemoteState;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.store.Version;
import io.github.arnebdt.cimnemom.text.RequestTexts;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The schemas of a dataset. The dataset keeps all their versions, the same as for its models. */
// [impl->dsn~schema-interface~1]
@RestController
class SchemaController {

    private static final String MESSAGE = "Load the schemas";

    private final StoreClient store;
    private final ModelChanges changes;
    private final SchemaCache cache;
    private final Schemas newSchemas;
    private final ImportBodies bodies;
    private final String solution;
    private final Datasets datasets;
    private final Map<String, ProfileChoices.Choice> usualChoices;

    SchemaController(StoreClient store, ModelChanges changes, SchemaCache cache, Schemas newSchemas, NmmSettings settings,
                     Datasets datasets, ImportBodies bodies) {
        this.usualChoices = ProfileChoices.usual("nmm.profile-choices", settings.profileChoices());
        this.datasets = datasets;
        this.store = store;
        this.changes = changes;
        this.cache = cache;
        this.newSchemas = newSchemas;
        this.solution = settings.solutionProfile();
        this.bodies = bodies;
    }

    /** Make a dataset. It contains the schemas from the directory of the operator, if there is one. */
    // [impl->dsn~dataset-type-choice~3]
    @Needs(Right.CONFIGURE)
    @PutMapping("/datasets/{name}")
    ResponseEntity<Void> create(@PathVariable String name, @RequestParam(required = false) String type) {
        datasets.create(name, DatasetType.of(type));
        if (!newSchemas.isEmpty()) {
            add(name, new Version(new Selector(Selector.MAIN, null, null, null), null, new Commit.Info("cimnemom", MESSAGE)), newSchemas.profiles());
        }
        return ResponseEntity.created(URI.create("/" + StoreClient.encode(name) + "/version/refs")).build();
    }

    /** The schemas of one version. A module compares them with the schemas that it needs. */
    @Needs(Right.READ)
    @GetMapping("/{dataset}/schemas")
    ResponseEntity<List<Schemas.Info>> list(@PathVariable String dataset, HttpServletRequest request) {
        var state = new RemoteState(store, dataset, store.resolve(dataset, Version.of(request).selector()));
        return ResponseEntity.ok().eTag("\"" + state.commit() + "\"").contentType(MediaType.APPLICATION_JSON)
                .body(cache.of(state).schemas().list(solution));
    }

    /** Add one RDFS file or an archive with RDFS files. A new schema replaces the schema with the same short name. */
    @Needs(Right.CONFIGURE)
    @PostMapping(path = "/{dataset}/schemas", consumes = {"application/rdf+xml", "application/xml", "text/xml", Archives.ZIP})
    ResponseEntity<Commit> add(@PathVariable String dataset, HttpServletRequest request) throws IOException {
        var version = Version.of(request);
        var in = bodies.small(request);
        var found = new ArrayList<CimProfile>();
        try (var texts = new RequestTexts("The schemas for " + dataset)) {
            if (Archives.isArchive(request.getContentType())) {
                Archives.read(in, bodies.smallArchive(), (name, content) -> {
                    if (name.endsWith(".rdf")) {
                        Schemas.read(content, name, texts).ifPresent(found::add);
                    }
                });
            } else {
                Schemas.read(in, "the request", texts).ifPresent(found::add);
            }
        }
        if (found.isEmpty()) {
            throw new VersionException(Code.INVALID, "The request contains no RDFS file with classes.");
        }
        return Requests.response(dataset, add(dataset, version, found));
    }

    /**
     * A profile that the program supplies.
     *
     * @param name       the short name of the profile
     * @param namespaces the namespaces of CIM in this dataset. If there are more, the administrator selects one of them.
     * @param isAdded    true if the dataset contains a version of this profile
     * @param isCurrent  true if the dataset contains exactly this profile and its shapes
     */
    record Supplied(String id, String name, String title, String release, List<String> namespaces, boolean isAdded, boolean isCurrent) {
    }

    // [impl->dsn~supplied-profiles~1]
    @Needs(Right.READ)
    @GetMapping("/{dataset}/supplied-profiles")
    List<Supplied> supplied(@PathVariable String dataset, HttpServletRequest request) {
        var state = new RemoteState(store, dataset, store.resolve(dataset, Version.of(request).selector()));
        var schemas = cache.of(state).schemas();
        return SuppliedProfile.all().stream().map(profile -> {
            var info = Schemas.EMPTY.with(List.of(profile.schema(Schemas.USUAL_NAMESPACE))).list().getFirst();
            var present = schemas.list().stream().filter(item -> item.name().equals(info.name())).findFirst();
            boolean isCurrent = present.isPresent() && schemas.with(List.of(profile.schema(present.get().cim()))).changes(state).isEmpty()
                    && profile.shapesIn(state, present.get().cim()).isEmpty();
            return new Supplied(profile.id(), info.name(), info.title(), info.release(), SuppliedProfile.namespaces(schemas, info.name()), present.isPresent(), isCurrent);
        }).toList();
    }

    /** Add a supplied profile and its shapes in one commit. It then uses the same namespace of CIM as the other schemas. */
    // [impl->dsn~supplied-profiles~1]
    @Needs(Right.CONFIGURE)
    @PostMapping("/{dataset}/supplied-profiles/{id}")
    ResponseEntity<Commit> addSupplied(@PathVariable String dataset, @PathVariable String id, @RequestParam(required = false) String cim, HttpServletRequest request) {
        var profile = SuppliedProfile.of(id);
        var version = Version.of(request);
        return Requests.response(dataset, changes.edit(dataset, version, "Add the profile " + id, state -> {
            var before = cache.of(state).schemas();
            var name = Schemas.EMPTY.with(List.of(profile.schema(Schemas.USUAL_NAMESPACE))).list().getFirst().name();
            var namespaces = SuppliedProfile.namespaces(before, name);
            if (namespaces.isEmpty()) {
                throw new VersionException(Code.INVALID, "Add the schemas of the grid first. The profile " + id + " must use their CIM namespace.");
            }
            if (cim == null ? namespaces.size() > 1 : !namespaces.contains(cim)) {
                throw new VersionException(Code.INVALID, "Use the parameter cim to select one of the CIM namespaces of this dataset: " + String.join(", ", namespaces));
            }
            var namespace = cim == null ? namespaces.getFirst() : cim;
            var after = before.with(List.of(profile.schema(namespace)));
            CimXml.requireProfiles(state, before, after);
            var result = after.changes(state);
            result.graphs().putAll(profile.shapesIn(state, namespace).graphs());
            return withChoices(state, after, result);
        }));
    }

    /** A profile with a decision keeps it, also with a new version of its schema. */
    // [impl->dsn~profile-choices~1]
    private Changes withChoices(RemoteState state, Schemas after, Changes result) {
        var choices = ProfileChoices.of(state.graph(ProfileChoices.GRAPH)).with(after, usualChoices);
        result.graphs().putAll(Changes.replace(state, ProfileChoices.GRAPH, choices.graph()).graphs());
        return result;
    }

    // [impl->dsn~schema-versions~1]
    private Result add(String dataset, Version version, Collection<CimProfile> added) {
        return changes.edit(dataset, version, MESSAGE, state -> {
            var before = cache.of(state).schemas();
            var after = before.with(added);
            CimXml.requireProfiles(state, before, after);
            return withChoices(state, after, after.changes(state));
        });
    }
}
