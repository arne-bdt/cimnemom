package io.github.arnebdt.cimnemom.web;

import de.soptim.opencgmes.cimxml.sparql.core.CimDatasetGraph;
import io.github.arnebdt.cimnemom.Datasets;
import io.github.arnebdt.cimnemom.ServerSettings;
import io.github.arnebdt.cimnemom.exchange.CimXml;
import io.github.arnebdt.cimnemom.exchange.ExchangeLog;
import io.github.arnebdt.cimnemom.exchange.ExchangeLog.Result;
import io.github.arnebdt.cimnemom.exchange.ExchangeLog.Type;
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
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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

    private static final Logger LOG = LoggerFactory.getLogger(CimXmlController.class);
    private static final String ZIP = "application/zip";
    private static final int MAX_ENTRIES = 1000;

    private final Datasets datasets;
    private final CimXml cimXml;
    private final long maxImportBytes;
    private final Duration queryTimeout;

    CimXmlController(Datasets datasets, ServerSettings settings) throws IOException {
        this.datasets = datasets;
        this.cimXml = new CimXml(settings.profilesDirectory());
        this.maxImportBytes = settings.maxImportSize().toBytes();
        this.queryTimeout = settings.queryTimeout();
    }

    /**
     * Import one document or all documents of an archive in one commit.
     *
     * @param graph   the name of the model part, or null
     * @param shapes  the graph with the shapes that the new data must not violate, or null for no validation
     * @param disable the IRIs of the shapes that the validator must ignore
     */
    @PostMapping(path = "/{dataset}/cimxml", consumes = {"application/xml", "text/xml", "application/rdf+xml", ZIP})
    ResponseEntity<Commit> load(@PathVariable String dataset, @RequestParam(required = false) String graph,
                                @RequestParam(required = false) String shapes, @RequestParam(required = false) List<String> disable,
                                HttpServletRequest request) throws IOException {
        var store = datasets.get(dataset);
        var version = Version.of(dataset, request);
        return record(dataset, Type.IMPORT, version, record -> {
            var part = graph == null ? null : VersionStore.graphName(graph);
            if (shapes == null && disable != null) {
                throw new VersionException(Code.INVALID, "The parameter disable needs the parameter shapes.");
            }
            var in = new LimitedInputStream(request.getInputStream(), maxImportBytes);
            var models = MediaType.parseMediaType(ZIP).equalsTypeAndSubtype(MediaType.parseMediaType(request.getContentType()))
                    ? readArchive(in) : List.of(cimXml.read(in));
            models.forEach(model -> record.models.add(model.getModelHeader().getModel().toString()));
            if (part != null && models.size() > 1) {
                throw new VersionException(Code.INVALID, "The parameter graph is not possible for an archive with more than one document.");
            }
            var commit = store.commit(version.branch(), version.expected(), version.info(message(models)), state -> {
                var changes = importAll(state, models, part);
                if (shapes != null) {
                    Validation.requireNoViolation(state.with(changes), Validation.named(state, shapes),
                            disable == null ? List.of() : disable, queryTimeout);
                }
                return changes;
            });
            record.commit = commit.map(Commit::id).orElse(null);
            record.result = commit.isPresent() ? Result.DONE : Result.NO_CHANGE;
            return version.response(store, commit);
        });
    }

    /** The data that an import or export supplies for the exchange log. */
    private static final class Exchange {
        private final List<String> models = new ArrayList<>();
        private UUID commit;
        private Result result = Result.DONE;
        private String detail;
    }

    private interface Action<T> {
        T execute(Exchange exchange) throws IOException;
    }

    /** Execute an import or export, and write its result to the exchange log. */
    private <T> T record(String dataset, Type type, Version version, Action<T> action) throws IOException {
        var exchange = new Exchange();
        try {
            return action.execute(exchange);
        } catch (IOException | RuntimeException e) {
            exchange.result = Result.FAILED;
            exchange.detail = String.valueOf(e.getMessage());
            throw e;
        } finally {
            try {
                datasets.exchangeLog(dataset).add(new ExchangeLog.Entry(Instant.now().truncatedTo(ChronoUnit.MILLIS), type,
                        exchange.result, version.info().author(), exchange.commit, exchange.models, exchange.detail));
            } catch (RuntimeException e) {
                // The import is complete at this time. An error message would tell the client the opposite.
                LOG.error("The server cannot write the exchange log of {}", dataset, e);
            }
        }
    }

    /** The imports and exports from new to old. */
    @GetMapping("/{dataset}/cimxml/log")
    List<ExchangeLog.Entry> log(@PathVariable String dataset, @RequestParam(defaultValue = "100") int limit) {
        if (limit < 1 || limit > MAX_ENTRIES) {
            throw new VersionException(Code.INVALID, "The limit must be from 1 to " + MAX_ENTRIES + ".");
        }
        return datasets.exchangeLog(dataset).entries(limit);
    }

    private List<CimDatasetGraph> readArchive(InputStream in) throws IOException {
        var models = new ArrayList<CimDatasetGraph>();
        try {
            // All documents together must be smaller than the limit.
            readArchive(in, 0, new AtomicLong(maxImportBytes), models);
        } catch (ZipException | EOFException e) {
            throw new VersionException(Code.INVALID, "This is not a complete ZIP archive: " + e.getMessage());
        }
        if (models.isEmpty()) {
            throw new VersionException(Code.INVALID, "The archive contains no XML document.");
        }
        var parts = new HashSet<Node>();
        var fullModels = models.stream().filter(CimDatasetGraph::isFullModel).toList();
        // One model does not need a name for its part, because the client can use the parameter graph.
        for (var model : fullModels.size() > 1 ? fullModels : List.<CimDatasetGraph>of()) {
            if (!parts.add(CimXml.partName(model.getModelHeader()))) {
                throw new VersionException(Code.INVALID, "The archive contains two full models of the same model part. "
                        + "Import them one after the other: " + model.getModelHeader().getModel());
            }
        }
        // A difference model can change a full model of the same archive.
        models.sort(Comparator.comparing(CimDatasetGraph::isDifferenceModel));
        return models;
    }

    /** Read an archive. It can contain one archive for each document. */
    private void readArchive(InputStream in, int depth, AtomicLong remaining, List<CimDatasetGraph> models) throws IOException {
        // The names of the entries can use an old character set. They are not important here.
        var zip = new ZipInputStream(in, StandardCharsets.ISO_8859_1);
        var content = new LimitedInputStream(zip, remaining);
        for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
            var name = entry.getName().toLowerCase(Locale.ROOT);
            if (name.endsWith(".xml")) {
                models.add(cimXml.read(content));
            } else if (name.endsWith(".zip")) {
                if (depth > 0) {
                    throw new VersionException(Code.INVALID, "The archive has too many levels.");
                }
                readArchive(content, depth + 1, remaining, models);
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
        var version = Version.of(dataset, request);
        record(dataset, Type.EXPORT, version, record -> {
            export(store, version, graph, from, dataset, response, record);
            return null;
        });
    }

    private void export(VersionStore store, Version version, String graph, String from, String dataset,
                        HttpServletResponse response, Exchange record) throws IOException {
        var commit = store.resolve(version.selector());
        record.commit = commit.id();
        var state = store.state(commit.id());
        var old = from == null ? null : store.state(new Selector(null, Selector.parseId(from), null, null));
        if (graph != null) {
            var part = VersionStore.graphName(graph);
            if (!state.contains(part)) {
                throw new VersionException(Code.NOT_FOUND, "There is no graph " + part);
            }
            ModelHeaders.model(state.graph(part)).ifPresent(model -> record.models.add(model.toString()));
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
        parts.forEach(part -> record.models.add(model(state, part).toString()));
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
