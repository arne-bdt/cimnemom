package io.github.arnebdt.cimnemom.web;

import de.soptim.opencgmes.cimxml.sparql.core.CimDatasetGraph;
import io.github.arnebdt.cimnemom.Datasets;
import io.github.arnebdt.cimnemom.ServerSettings;
import io.github.arnebdt.cimnemom.exchange.CimXml;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.DatasetState;
import io.github.arnebdt.cimnemom.version.ModelHeaders;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionStore;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Import and export of CIMXML files and of ZIP archives with CIMXML files. */
// [impl->dsn~cimxml-interface~2]
@RestController
class CimXmlController {

    private static final String ZIP = "application/zip";

    private final Datasets datasets;
    private final CimXml cimXml;
    private final long maxImportBytes;

    CimXmlController(Datasets datasets, ServerSettings settings) throws IOException {
        this.datasets = datasets;
        this.cimXml = new CimXml(settings.profilesDirectory());
        this.maxImportBytes = settings.maxImportSize().toBytes();
    }

    /** Import one document or all documents of an archive in one commit. */
    @PostMapping(path = "/{dataset}/cimxml", consumes = {"application/xml", "text/xml", "application/rdf+xml", ZIP})
    ResponseEntity<Commit> load(@PathVariable String dataset, HttpServletRequest request) throws IOException {
        var store = datasets.get(dataset);
        var version = Version.of(dataset, request);
        var graph = request.getParameter("graph");
        var part = graph == null ? null : VersionStore.graphName(graph);
        var in = new LimitedInputStream(request.getInputStream(), maxImportBytes);
        var models = MediaType.parseMediaType(ZIP).equalsTypeAndSubtype(MediaType.parseMediaType(request.getContentType()))
                ? readArchive(in) : List.of(cimXml.read(in));
        if (part != null && models.size() > 1) {
            throw new VersionException(Code.INVALID, "The parameter graph is not possible for an archive with more than one document.");
        }
        var commit = store.commit(version.branch(), version.expected(), version.info(message(models)),
                state -> importAll(state, models, part));
        return version.response(store, commit);
    }

    private List<CimDatasetGraph> readArchive(InputStream in) throws IOException {
        var models = new ArrayList<CimDatasetGraph>();
        try {
            // All documents together must be smaller than the limit.
            readArchive(new LimitedInputStream(in, maxImportBytes), 0, models);
        } catch (ZipException | EOFException e) {
            throw new VersionException(Code.INVALID, "This is not a complete ZIP archive: " + e.getMessage());
        }
        if (models.isEmpty()) {
            throw new VersionException(Code.INVALID, "The archive contains no XML document.");
        }
        var parts = new HashSet<Node>();
        for (var model : models) {
            if (model.isFullModel() && !parts.add(CimXml.partName(model.getModelHeader()))) {
                throw new VersionException(Code.INVALID, "The archive contains two full models of the same model part. "
                        + "Import them one after the other: " + model.getModelHeader().getModel());
            }
        }
        // A difference model can change a full model of the same archive.
        models.sort(Comparator.comparing(CimDatasetGraph::isDifferenceModel));
        return models;
    }

    /** Read an archive. It can contain one archive for each document. */
    private void readArchive(InputStream in, int depth, List<CimDatasetGraph> models) throws IOException {
        // The names of the entries can use an old character set. They are not important here.
        var zip = new ZipInputStream(in, StandardCharsets.ISO_8859_1);
        var content = new LimitedInputStream(zip, maxImportBytes);
        for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
            var name = entry.getName().toLowerCase(Locale.ROOT);
            if (name.endsWith(".xml")) {
                models.add(cimXml.read(content));
            } else if (name.endsWith(".zip")) {
                if (depth > 0) {
                    throw new VersionException(Code.INVALID, "The archive has too many levels.");
                }
                readArchive(content, depth + 1, models);
            }
        }
    }

    private Changes importAll(DatasetState start, List<CimDatasetGraph> models, Node part) {
        if (models.size() == 1) {
            return cimXml.changes(start, models.getFirst(), part);
        }
        var state = start;
        var waiting = new ArrayList<>(models);
        while (!waiting.isEmpty()) {
            VersionException problem = null;
            var progress = false;
            for (var model : List.copyOf(waiting)) {
                try {
                    state = state.with(cimXml.changes(state, model, part));
                    waiting.remove(model);
                    progress = true;
                } catch (VersionException e) {
                    // The sequence of difference models in an archive is not known. Try again after the others.
                    if (!model.isDifferenceModel()) {
                        throw e;
                    }
                    problem = e;
                }
            }
            if (!progress) {
                throw problem;
            }
        }
        return start.changesTo(state);
    }

    private static String message(List<CimDatasetGraph> models) {
        return "Import " + (models.size() == 1 ? models.getFirst().getModelHeader().getModel() : models.size() + " models");
    }

    /**
     * Export model parts.
     *
     * @param graph the name of a model part, or null for an archive with all model parts
     * @param from  an older commit, to get difference models, or null to get full models
     */
    @GetMapping("/{dataset}/cimxml")
    void export(@PathVariable String dataset, @RequestParam(required = false) String graph,
                @RequestParam(required = false) String from, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        var store = datasets.get(dataset);
        var commit = store.resolve(Version.of(dataset, request).selector());
        var state = store.state(commit.id());
        var old = from == null ? null : store.state(new Selector(null, Selector.parseId(from), null, null));
        if (graph != null) {
            var part = VersionStore.graphName(graph);
            if (!state.contains(part)) {
                throw new VersionException(Code.NOT_FOUND, "There is no graph " + part);
            }
            var out = Responses.start(response, MediaType.APPLICATION_XML, commit);
            attachment(response, fileName(state.graph(part)));
            if (old == null) {
                cimXml.writeFull(state.graph(part), out);
            } else {
                cimXml.writeDifference(old.graph(part), state.graph(part), out);
            }
            return;
        }
        if (old != null) {
            old.graphNames().stream().filter(name -> hasModel(old, name) && !hasModel(state, name)).findFirst().ifPresent(name -> {
                throw new VersionException(Code.INVALID, "A difference model cannot tell that a model part was deleted: " + name
                        + " Export the other model parts one after the other with the parameter graph.");
            });
        }
        var parts = state.graphNames().stream().filter(name -> hasModel(state, name))
                .filter(name -> old == null || !hasModel(old, name) || !model(old, name).equals(model(state, name)))
                .sorted(Comparator.comparing(Node::toString)).toList();
        if (parts.isEmpty()) {
            throw new VersionException(Code.NOT_FOUND, "There is no model part for the export.");
        }
        // Find a problem before the client gets the first model.
        parts.stream().filter(name -> old == null || !hasModel(old, name)).map(state::graph).forEach(CimXml::checkFull);
        var out = Responses.start(response, MediaType.parseMediaType(ZIP), commit);
        attachment(response, dataset + ".zip");
        var names = new HashSet<String>();
        try (var zip = new ZipOutputStream(out)) {
            for (var part : parts) {
                var name = fileName(state.graph(part));
                for (int i = 2; !names.add(name); i++) {
                    name = fileName(state.graph(part)).replaceFirst("[.]xml$", "-" + i + ".xml");
                }
                zip.putNextEntry(new ZipEntry(name));
                write(old, state, part, new ContentOutputStream(zip));
                zip.closeEntry();
            }
        }
    }

    private void write(DatasetState old, DatasetState state, Node part, OutputStream out) {
        // A difference archive contains a full model for each new model part.
        if (old == null || !hasModel(old, part)) {
            cimXml.writeFull(state.graph(part), out);
        } else {
            cimXml.writeDifference(old.graph(part), state.graph(part), out);
        }
    }

    private static boolean hasModel(DatasetState state, Node part) {
        return ModelHeaders.model(state.graph(part)).isPresent();
    }

    private static Node model(DatasetState state, Node part) {
        return ModelHeaders.model(state.graph(part)).orElseThrow();
    }

    private static String fileName(Graph part) {
        var model = ModelHeaders.model(part).map(Node::toString).orElse("model");
        return model.replaceFirst("^urn:uuid:", "").replaceAll("[^A-Za-z0-9._-]", "_") + ".xml";
    }

    private static void attachment(HttpServletResponse response, String name) {
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + name + "\"");
    }
}
