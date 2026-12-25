package io.github.arnebdt.cimnemom.nmm;

import de.soptim.opencgmes.cimxml.graph.CimProfile;
import io.github.arnebdt.cimnemom.nmm.ModelChanges.Result;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.web.LimitedInputStream;
import jakarta.servlet.http.HttpServletRequest;
import java.io.EOFException;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.ZipException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;

/** The schemas of a dataset. The dataset keeps all their versions, the same as for its models. */
// [impl->dsn~schema-interface~1]
@RestController
class SchemaController {

    private static final String ZIP = "application/zip";

    private final StoreClient store;
    private final ModelChanges changes;
    private final SchemaCache cache;
    private final Schemas newSchemas;
    private final long maxBytes;
    private final DatasetController datasets;

    SchemaController(StoreClient store, ModelChanges changes, SchemaCache cache, Schemas newSchemas, NmmSettings settings,
                     DatasetController datasets) {
        this.datasets = datasets;
        this.store = store;
        this.changes = changes;
        this.cache = cache;
        this.newSchemas = newSchemas;
        this.maxBytes = settings.maxImportSize().toBytes();
    }

    /** Make a dataset. It contains the schemas from the directory of the operator, if there is one. */
    @Needs(Right.CONFIGURE)
    @PutMapping("/datasets/{name}")
    ResponseEntity<Void> create(@PathVariable String name, HttpServletRequest request) {
        datasets.create(name, null);
        if (!newSchemas.isEmpty()) {
            add(name, Selector.MAIN, null, new Commit.Info("cimnemom", "Load the schemas"), newSchemas.profiles(), request);
        }
        return ResponseEntity.created(URI.create("/" + StoreClient.encode(name) + "/version/refs")).build();
    }

    /** The schemas of one version. A module compares them with the schemas that it needs. */
    @Needs(Right.READ)
    @GetMapping("/{dataset}/schemas")
    ResponseEntity<List<Schemas.Info>> list(@PathVariable String dataset, HttpServletRequest request) {
        var state = new RemoteState(store, dataset, store.resolve(dataset, Version.of(request).selector()));
        return ResponseEntity.ok().eTag("\"" + state.commit() + "\"").contentType(MediaType.APPLICATION_JSON)
                .body(cache.of(state).schemas().list());
    }

    /** Add one RDFS file or an archive with RDFS files. A new schema replaces the schema with the same short name. */
    @Needs(Right.CONFIGURE)
    @PostMapping(path = "/{dataset}/schemas", consumes = {"application/rdf+xml", "application/xml", "text/xml", ZIP})
    ResponseEntity<Commit> add(@PathVariable String dataset, HttpServletRequest request) throws IOException {
        var version = Version.of(request);
        var in = new LimitedInputStream(request.getInputStream(), maxBytes);
        var found = new ArrayList<CimProfile>();
        if (MediaType.parseMediaType(ZIP).equalsTypeAndSubtype(MediaType.parseMediaType(request.getContentType()))) {
            try {
                CimXmlController.readArchive(in, 0, new AtomicLong(maxBytes), (name, content) -> {
                    if (name.endsWith(".rdf")) {
                        Schemas.read(content, name).ifPresent(found::add);
                    }
                });
            } catch (ZipException | EOFException e) {
                throw new VersionException(Code.INVALID, "This is not a complete ZIP archive: " + e.getMessage());
            }
        } else {
            Schemas.read(in, "the request").ifPresent(found::add);
        }
        if (found.isEmpty()) {
            throw new VersionException(Code.INVALID, "The request contains no RDFS file with classes.");
        }
        var info = version.info().message().isEmpty() ? new Commit.Info(version.info().author(), "Load the schemas") : version.info();
        return StoreController.response(dataset, add(dataset, version.branch(), version.expected(), info, found, request));
    }

    // [impl->dsn~schema-versions~1]
    private Result add(String dataset, String branch, UUID expected, Commit.Info info, Collection<CimProfile> added,
                       HttpServletRequest request) {
        return ModelChanges.repeat(dataset, StoreController.headers(request), () -> {
            var state = new RemoteState(store, dataset, expected != null ? expected : store.head(dataset, branch));
            var before = cache.of(state).schemas();
            var after = before.with(added);
            CimXml.requireProfiles(state, before, after);
            var result = after.changes(state);
            return result.isEmpty() ? new Result(state.commit(), null) : changes.commit(dataset, branch, state.commit(), info, result, "");
        });
    }
}
