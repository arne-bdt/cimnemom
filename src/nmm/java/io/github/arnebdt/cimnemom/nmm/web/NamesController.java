package io.github.arnebdt.cimnemom.nmm.web;

import io.github.arnebdt.cimnemom.nmm.access.Needs;
import io.github.arnebdt.cimnemom.nmm.access.Right;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.cache.WorkingDataCache;
import io.github.arnebdt.cimnemom.nmm.change.ModelChanges;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.model.ExternalNames;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.store.CommitOptions;
import io.github.arnebdt.cimnemom.nmm.store.RemoteState;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.store.Version;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.web.LimitedInputStream;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Objects;
import java.util.stream.Collectors;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The names of the objects in other systems, as CSV files. */
// [impl->dsn~external-names-interface~2]
@RestController
class NamesController {

    private static final String CSV = "text/csv";

    private final StoreClient store;
    private final ModelChanges changes;
    private final Users users;
    private final WorkingDataCache workingData;
    private final long maxBytes;

    NamesController(StoreClient store, ModelChanges changes, Users users, WorkingDataCache workingData, NmmSettings settings) {
        this.workingData = workingData;
        this.store = store;
        this.changes = changes;
        this.users = users;
        this.maxBytes = settings.maxImportSize().toBytes();
    }

    @Needs(Right.READ)
    @GetMapping("/{dataset}/names/{system}")
    ResponseEntity<byte[]> get(@PathVariable String dataset, @PathVariable String system, @RequestParam String mas, HttpServletRequest request) {
        var graph = graph(dataset, system, mas);
        var state = new RemoteState(store, dataset, store.resolve(dataset, Version.of(request).selector()));
        requireList(state, graph);
        return ResponseEntity.ok().eTag("\"" + state.commit() + "\"").contentType(MediaType.parseMediaType(CSV + ";charset=UTF-8"))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(system + ".csv").build().toString())
                .body(ExternalNames.write(state.graph(graph)));
    }

    /** Replace the complete list. Thus a different system can send its list each night, and the commit contains only the differences. */
    @Needs(Right.EDIT)
    @PutMapping(path = "/{dataset}/names/{system}", consumes = CSV)
    ResponseEntity<Commit> put(@PathVariable String dataset, @PathVariable String system, @RequestParam String mas, HttpServletRequest request) throws IOException {
        var graph = graph(dataset, system, mas);
        var content = ExternalNames.read(new LimitedInputStream(request.getInputStream(), maxBytes));
        var version = Version.of(request);
        requireSameAuthority(dataset, version, mas);
        return replace(dataset, version, graph, content, "Load the names of " + system);
    }

    @Needs(Right.EDIT)
    @DeleteMapping("/{dataset}/names/{system}")
    ResponseEntity<Commit> delete(@PathVariable String dataset, @PathVariable String system, @RequestParam String mas, HttpServletRequest request) {
        return replace(dataset, Version.of(request), graph(dataset, system, mas), null, "Delete the names of " + system);
    }

    private Node graph(String dataset, String system, String mas) {
        var graph = ExternalNames.graph(system, mas);
        users.forReading(dataset).requireRead(graph);
        return graph;
    }

    /** The name of a graph contains a short form of the authority. The list must not replace the list of a different authority with the same short form. */
    private void requireSameAuthority(String dataset, Version version, String mas) {
        var owner = Part.owner(mas);
        var known = workingData.of(dataset, version.start(store, dataset).commit()).values().stream().filter(data -> data.part().owner().equals(owner))
                .map(WorkingData::authority).filter(Objects::nonNull).collect(Collectors.toSet());
        if (!known.isEmpty() && !known.contains(mas) && !mas.equals(owner)) {
            throw new VersionException(Code.MODEL_CONFLICT, "The data with the short name " + owner + " belongs to the authority " + known.iterator().next() + ", and not to " + mas + ".");
        }
    }

    private static void requireList(RemoteState state, Node graph) {
        if (state.size(graph) == 0) {
            throw new VersionException(Code.NOT_FOUND, "There is no list " + graph + ".");
        }
    }

    /** @param content the new list, or null to delete the list */
    private ResponseEntity<Commit> replace(String dataset, Version version, Node graph, Graph content, String message) {
        return Requests.response(dataset, ModelChanges.repeat(dataset, version.branch(), version.expected() != null, () -> {
            var state = version.start(store, dataset);
            if (content == null) {
                requireList(state, graph);
            }
            var result = Changes.replace(state, graph, content == null ? GraphMemFactory.empty() : content);
            return result.isEmpty() ? new ModelChanges.Result(state.commit(), null)
                    : changes.commit(dataset, version.branch(), state.commit(), version.info(message), result, CommitOptions.NONE);
        }));
    }
}
