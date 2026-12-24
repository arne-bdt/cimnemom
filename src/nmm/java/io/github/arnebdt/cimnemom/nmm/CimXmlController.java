package io.github.arnebdt.cimnemom.nmm;

import de.soptim.opencgmes.cimxml.sparql.core.CimDatasetGraph;
import io.github.arnebdt.cimnemom.nmm.ExchangeLog.Result;
import io.github.arnebdt.cimnemom.nmm.ExchangeLog.Type;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.State;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.web.ContentOutputStream;
import io.github.arnebdt.cimnemom.web.LimitedInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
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
// [impl->dsn~cimxml-interface~7]
@RestController
class CimXmlController {

    private static final Logger LOG = LoggerFactory.getLogger(CimXmlController.class);
    private static final String ZIP = "application/zip";
    private static final int MAX_ENTRIES = 1000;
    private static final int BYTES_BEFORE_SENDING = 1 << 20;

    private final StoreClient store;
    private final ModelChanges changes;
    private final SchemaCache schemas;
    private final ExchangeLog exchangeLog;
    private final long maxImportBytes;

    CimXmlController(StoreClient store, ModelChanges changes, SchemaCache schemas, ExchangeLog exchangeLog, NmmSettings settings) {
        this.store = store;
        this.changes = changes;
        this.schemas = schemas;
        this.exchangeLog = exchangeLog;
        this.maxImportBytes = settings.maxImportSize().toBytes();
    }

    /**
     * Import one document or all documents of an archive in one commit.
     *
     * @param grid    the name of the grid if the dataset contains more than one grid, or null
     * @param kind    grid, boundary or common, or null if the header gives the purpose of the files
     * @param shapes  the graph with the shapes that the new data must not violate, or null for no validation
     * @param disable the IRIs of the shapes that the store must ignore
     */
    @PostMapping(path = "/{dataset}/cimxml", consumes = {"application/xml", "text/xml", "application/rdf+xml", ZIP})
    ResponseEntity<Commit> load(@PathVariable String dataset, @RequestParam(required = false) String grid,
                                @RequestParam(required = false) String kind,
                                @RequestParam(required = false) String shapes, @RequestParam(required = false) List<String> disable,
                                HttpServletRequest request) throws IOException {
        var version = Version.of(request);
        return record(dataset, Type.IMPORT, version, record -> {
            if (shapes == null && disable != null) {
                throw new VersionException(Code.INVALID, "The parameter disable needs the parameter shapes.");
            }
            var target = new Part.Target(grid, Part.Kind.parse(kind));
            var in = new LimitedInputStream(request.getInputStream(), maxImportBytes);
            // The schemas of the dataset tell how to read the files.
            var known = new RemoteState(store, dataset, version.expected() != null ? version.expected() : store.head(dataset, version.branch()));
            var schemasKey = schemas.key(known);
            var cimXml = schemas.of(known);
            var models = MediaType.parseMediaType(ZIP).equalsTypeAndSubtype(MediaType.parseMediaType(request.getContentType()))
                    ? readArchive(in, target, cimXml) : List.of(cimXml.read(in));
            models.forEach(model -> record.models.add(model.getModelHeader().getModel().toString()));
            var result = ModelChanges.repeat(dataset, StoreController.headers(request), () -> load(dataset, version, schemasKey, cimXml, models, target, shapes, disable));
            record.commit = result.commit() == null ? null : result.commit().id();
            record.result = result.commit() == null ? Result.NO_CHANGE : Result.DONE;
            return StoreController.response(dataset, result);
        });
    }

    private ModelChanges.Result load(String dataset, Version version, SchemaCache.Key schemasKey, CimXml cimXml, List<CimDatasetGraph> models,
                                     Part.Target target, String shapes, List<String> disable) {
        // If the expected commit is not the newest commit, the store rejects the change.
        var head = version.expected() != null ? version.expected() : store.head(dataset, version.branch());
        var start = new RemoteState(store, dataset, head);
        if (!schemas.key(start).equals(schemasKey)) {
            throw new VersionException(Code.MODEL_CONFLICT, "A different client changed the schemas during the import. Send the files again.");
        }
        var state = new ChangedState(start);
        importAll(state, cimXml, models, target);
        var result = state.changes();
        if (result.isEmpty() && shapes == null) {
            var newest = store.head(dataset, version.branch());
            if (version.expected() != null && !newest.equals(head)) {
                throw new VersionException(Code.PRECONDITION_FAILED, "The newest commit of the branch is " + newest + ", and not " + head);
            }
            return new ModelChanges.Result(head, null);
        }
        var parameters = new StringBuilder();
        if (shapes != null) {
            parameters.append("&shapes=").append(StoreClient.encode(shapes))
                    .append(StoreClient.graphParameters(StoreController.models(state.graphNames().stream())));
            for (var shape : disable == null ? List.<String>of() : disable) {
                parameters.append("&disable=").append(StoreClient.encode(shape));
            }
        }
        var info = version.info().message().isEmpty() ? new Commit.Info(version.info().author(), message(models)) : version.info();
        return changes.commit(dataset, version.branch(), head, info, result, parameters.toString());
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
                exchangeLog.add(dataset, new ExchangeLog.Entry(Instant.now().truncatedTo(ChronoUnit.MILLIS), type,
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
        // An unknown dataset gives an error.
        store.head(dataset, Selector.MAIN);
        return exchangeLog.entries(dataset, limit);
    }

    private List<CimDatasetGraph> readArchive(InputStream in, Part.Target target, CimXml cimXml) throws IOException {
        var models = new ArrayList<CimDatasetGraph>();
        try {
            // All documents together must be smaller than the limit.
            readArchive(in, 0, new AtomicLong(maxImportBytes), (name, content) -> {
                if (name.endsWith(".xml")) {
                    models.add(cimXml.read(content));
                }
            });
        } catch (ZipException | EOFException e) {
            throw new VersionException(Code.INVALID, "This is not a complete ZIP archive: " + e.getMessage());
        }
        if (models.isEmpty()) {
            throw new VersionException(Code.INVALID, "The archive contains no XML document.");
        }
        var parts = new HashSet<Part>();
        for (var model : models) {
            if (model.isFullModel() && !parts.add(cimXml.part(model.getModelHeader(), target))) {
                throw new VersionException(Code.INVALID, "The archive contains two full models of the same model part. "
                        + "Import them one after the other. For two grids, use the parameter grid: " + model.getModelHeader().getModel());
            }
        }
        // A difference model can change a full model of the same archive.
        models.sort(Comparator.comparing(CimDatasetGraph::isDifferenceModel));
        return models;
    }

    /** Reads one file of an archive. */
    interface Reader {
        void read(String name, InputStream content) throws IOException;
    }

    /** Read an archive. It can contain one archive for each document. */
    static void readArchive(InputStream in, int depth, AtomicLong remaining, Reader reader) throws IOException {
        // The names of the entries can use an old character set. They are not important here.
        var zip = new ZipInputStream(in, StandardCharsets.ISO_8859_1);
        var content = new LimitedInputStream(zip, remaining);
        for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
            var name = entry.getName().toLowerCase(Locale.ROOT);
            if (name.endsWith(".zip")) {
                if (depth > 0) {
                    throw new VersionException(Code.INVALID, "The archive has too many levels.");
                }
                readArchive(content, depth + 1, remaining, reader);
            } else {
                reader.read(name, content);
            }
        }
    }

    private static void importAll(ChangedState state, CimXml cimXml, List<CimDatasetGraph> models, Part.Target target) {
        var waiting = new ArrayList<>(models);
        while (!waiting.isEmpty()) {
            VersionException problem = null;
            var progress = false;
            for (var model : List.copyOf(waiting)) {
                try {
                    state.apply(cimXml.changes(state, model, target));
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
    }

    private static String message(List<CimDatasetGraph> models) {
        return "Import " + (models.size() == 1 ? models.getFirst().getModelHeader().getModel() : models.size() + " models");
    }

    /**
     * Export model parts.
     *
     * @param graph the name of a model graph, or null for an archive with all model parts
     * @param from  an older commit, to get difference models, or null to get full models
     */
    @GetMapping("/{dataset}/cimxml")
    void export(@PathVariable String dataset, @RequestParam(required = false) String graph,
                @RequestParam(required = false) String from, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        var version = Version.of(request);
        record(dataset, Type.EXPORT, version, record -> {
            export(version, graph, from, dataset, response, record);
            return null;
        });
    }

    private void export(Version version, String graph, String from, String dataset,
                        HttpServletResponse response, Exchange record) throws IOException {
        var state = new RemoteState(store, dataset, store.resolve(dataset, version.selector()));
        record.commit = state.commit();
        var old = from == null ? null : new RemoteState(store, dataset, Selector.parseId(from));
        response.setHeader(HttpHeaders.ETAG, "\"" + state.commit() + "\"");
        var cimXml = schemas.of(state);
        if (graph != null) {
            var part = Part.all(state).stream().filter(p -> p.model().toString().equals(graph)).findFirst()
                    .orElseThrow(() -> new VersionException(Code.NOT_FOUND, "There is no model " + graph));
            record.models.add(model(state, part).toString());
            // Write the document first. Then an error message is still possible.
            var document = new ByteArrayOutputStream();
            write(cimXml, old, state, part, document);
            response.setContentType(MediaType.APPLICATION_XML_VALUE);
            attachment(response, fileName(state, part));
            document.writeTo(response.getOutputStream());
            return;
        }
        if (old != null) {
            Part.all(old).stream().filter(part -> !state.contains(part.header())).findFirst().ifPresent(part -> {
                throw new VersionException(Code.INVALID, "A difference model cannot tell that a model part was deleted: " + part.model()
                        + " Export the other model parts one after the other with the parameter graph.");
            });
        }
        var parts = Part.all(state).stream()
                .filter(part -> old == null || !old.contains(part.header()) || !model(old, part).equals(model(state, part))).toList();
        if (parts.isEmpty()) {
            throw new VersionException(Code.NOT_FOUND, "There is no model part for the export.");
        }
        parts.forEach(part -> record.models.add(model(state, part).toString()));
        // Find a problem before the client gets the first model.
        parts.stream().filter(part -> old == null || !old.contains(part.header()))
                .forEach(part -> CimXml.checkFull(state.graph(part.header()), state.graph(part.model())));
        response.setBufferSize(BYTES_BEFORE_SENDING);
        response.setContentType(ZIP);
        attachment(response, dataset + ".zip");
        var names = new HashSet<String>();
        try (var zip = new ZipOutputStream(new ContentOutputStream(response.getOutputStream()))) {
            for (var part : parts) {
                var name = fileName(state, part);
                for (int i = 2; !names.add(name); i++) {
                    name = fileName(state, part).replaceFirst("[.]xml$", "-" + i + ".xml");
                }
                zip.putNextEntry(new ZipEntry(name));
                write(cimXml, old, state, part, new ContentOutputStream(zip));
                zip.closeEntry();
            }
        }
    }

    private static void write(CimXml cimXml, State old, State state, Part part, OutputStream out) {
        // A difference archive contains a full model for each new model part.
        if (old == null || !old.contains(part.header())) {
            cimXml.writeFull(state.graph(part.header()), state.graph(part.model()), out);
        } else {
            cimXml.writeDifference(old.graph(part.header()), old.graph(part.model()), state.graph(part.header()), state.graph(part.model()), out);
        }
    }

    private static Node model(State state, Part part) {
        return ModelHeaders.model(state.graph(part.header())).orElseThrow(
                () -> new VersionException(Code.INVALID, "The graph " + part.header() + " has no md:FullModel and no dcat:Dataset."));
    }

    private static String fileName(State state, Part part) {
        return model(state, part).toString().replaceFirst("^urn:uuid:", "").replaceAll("[^A-Za-z0-9._-]", "_") + ".xml";
    }

    private static void attachment(HttpServletResponse response, String name) {
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + name + "\"");
    }
}
