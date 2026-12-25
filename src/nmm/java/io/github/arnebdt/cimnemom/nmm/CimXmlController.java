package io.github.arnebdt.cimnemom.nmm;

import de.soptim.opencgmes.cimxml.sparql.core.CimDatasetGraph;
import io.github.arnebdt.cimnemom.nmm.ExchangeLog.Result;
import io.github.arnebdt.cimnemom.nmm.ExchangeLog.Type;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.web.Access;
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
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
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
// [impl->dsn~cimxml-interface~8]
@RestController
class CimXmlController {

    private static final Logger LOG = LoggerFactory.getLogger(CimXmlController.class);
    private static final String ZIP = "application/zip";
    /** The number of models that the archive of a scenario does not contain. */
    private static final String LEFT_OUT = "Cimnemom-Left-Out";
    private static final int MAX_ENTRIES = 1000;
    private static final int BYTES_BEFORE_SENDING = 1 << 20;

    private final Users users;
    private final StoreClient store;
    private final ModelChanges changes;
    private final SchemaCache schemas;
    private final ExchangeLog exchangeLog;
    private final Register register;
    private final WorkingDataCache workingData;
    private final Contexts contexts;
    private final Exporter exporter;
    private final long maxImportBytes;

    CimXmlController(StoreClient store, ModelChanges changes, SchemaCache schemas, ExchangeLog exchangeLog,
                     Register register, WorkingDataCache workingData, Contexts contexts, Exporter exporter, NmmSettings settings, Users users) {
        this.users = users;
        this.store = store;
        this.changes = changes;
        this.schemas = schemas;
        this.exchangeLog = exchangeLog;
        this.register = register;
        this.workingData = workingData;
        this.contexts = contexts;
        this.exporter = exporter;
        this.maxImportBytes = settings.maxImportSize().toBytes();
    }

    /**
     * Import one document or all documents of an archive.
     *
     * @param mas     the authority of the files whose headers contain none, or null
     * @param kind    grid, boundary or common, or null if the header gives the purpose of the files
     * @param shapes  the graph with the shapes that the new data must not violate, or null for no validation
     * @param disable the IRIs of the shapes that the store must ignore
     */
    @Needs(Right.EDIT)
    @PostMapping(path = "/{dataset}/cimxml", consumes = {"application/xml", "text/xml", "application/rdf+xml", ZIP})
    ResponseEntity<Commit> load(@PathVariable String dataset, @RequestParam(required = false) String mas,
                                @RequestParam(required = false) String kind,
                                @RequestParam(required = false) String shapes, @RequestParam(required = false) List<String> disable,
                                HttpServletRequest request) throws IOException {
        var version = Version.of(request);
        return record(dataset, Type.IMPORT, version, record -> {
            if (shapes == null && disable != null) {
                throw new VersionException(Code.INVALID, "The parameter disable needs the parameter shapes.");
            }
            var target = new Part.Target(mas, Part.Kind.parse(kind));
            var in = new LimitedInputStream(request.getInputStream(), maxImportBytes);
            // The schemas of the dataset tell how to read the files.
            var known = new RemoteState(store, dataset, version.expected() != null ? version.expected() : store.head(dataset, version.branch()));
            var schemasKey = schemas.key(known);
            var cimXml = schemas.of(known);
            var models = MediaType.parseMediaType(ZIP).equalsTypeAndSubtype(MediaType.parseMediaType(request.getContentType()))
                    ? readArchive(in, cimXml) : List.of(cimXml.read(in));
            models.forEach(model -> record.models.add(model.getModelHeader().getModel().toString()));
            var result = ModelChanges.repeat(dataset, StoreController.headers(request), () -> load(dataset, version, schemasKey, cimXml, models, target, shapes, disable));
            record.commit = result.commit() == null ? null : result.commit().id();
            record.result = result.commit() == null ? Result.NO_CHANGE : Result.DONE;
            return StoreController.response(dataset, result);
        });
    }

    private Importer.Reader reader(String dataset, UUID head, Access access) {
        return new Importer.Reader() {
            @Override
            public Graph read(UUID commit, Node graph) {
                return store.graphOrEmpty(dataset, commit, graph);
            }

            @Override
            public Map<String, Register.Entry> models(Collection<String> ids) {
                return register.models(dataset, ids);
            }

            @Override
            public List<Register.Entry> exchanged(Node graph) {
                return register.graphs(dataset, List.of(graph.getURI()));
            }

            @Override
            public boolean contains(UUID commit) {
                return store.contains(dataset, head, commit);
            }

            @Override
            public Access access() {
                return access;
            }
        };
    }

    /** A temporary branch can disappear with its commits. The register must not refer to them, because a client can send the models again. */
    // [impl->dsn~edit-session~1]
    private void forgetDiscarded(String dataset, List<CimDatasetGraph> models) {
        var ids = models.stream().map(model -> model.getModelHeader().getModel().toString()).toList();
        var discarded = register.models(dataset, ids).values().stream().map(Register.Entry::revision).distinct()
                .filter(revision -> !store.contains(dataset, revision, revision)).toList();
        if (!discarded.isEmpty()) {
            register.delete(dataset, discarded);
        }
    }

    private ModelChanges.Result load(String dataset, Version version, SchemaCache.Key schemasKey, CimXml cimXml, List<CimDatasetGraph> models,
                                     Part.Target target, String shapes, List<String> disable) {
        // If the expected commit is not the newest commit, the store rejects the change.
        var head = version.expected() != null ? version.expected() : store.head(dataset, version.branch());
        var start = new RemoteState(store, dataset, head);
        if (!schemas.key(start).equals(schemasKey)) {
            throw new VersionException(Code.MODEL_CONFLICT, "A different client changed the schemas during the import. Send the files again.");
        }
        forgetDiscarded(dataset, models);
        var plan = new Importer(start, workingData.of(dataset, head), cimXml, reader(dataset, head, users.forChange(dataset, version.branch())), target,
                Instant.now().truncatedTo(ChronoUnit.MILLIS)).plan(models);
        users.requireAnyChange(dataset, version.branch(), plan.sent());
        if (plan.main().changes().isEmpty() && shapes == null && version.expected() != null) {
            var newest = store.head(dataset, version.branch());
            if (!newest.equals(head)) {
                throw new VersionException(Code.PRECONDITION_FAILED, "The newest commit of the branch is " + newest + ", and not " + head);
            }
        }
        var parameters = new StringBuilder("&id=" + plan.main().commit());
        if (shapes != null) {
            parameters.append("&shapes=").append(StoreClient.encode(shapes)).append(StoreClient.graphParameters(List.copyOf(plan.data())));
            for (var shape : disable == null ? List.<String>of() : disable) {
                parameters.append("&disable=").append(StoreClient.encode(shape));
            }
        }
        var info = version.info().message().isEmpty() ? new Commit.Info(version.info().author(), message(models)) : version.info();
        // The commits beside the branch come first. If the main commit fails, nobody can see them.
        Commit last = null;
        for (var step : plan.beside()) {
            var older = new Commit.Info(info.author(), "Older versions: " + info.message().substring(0, Math.min(info.message().length(), 1000)));
            last = changes.commit(dataset, version.branch(), head, older, step.changes(), "&beside=true&id=" + step.commit()).commit();
        }
        var result = plan.main().changes().isEmpty() && shapes == null ? new ModelChanges.Result(head, null)
                : changes.commit(dataset, version.branch(), head, info, plan.main().changes(), parameters.toString());
        register.add(dataset, plan.entries());
        return result.commit() == null && last != null ? new ModelChanges.Result(head, last) : result;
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
            exchange.detail = users.visible(String.valueOf(e.getMessage()));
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
    @Needs(Right.READ)
    @GetMapping("/{dataset}/cimxml/log")
    List<ExchangeLog.Entry> log(@PathVariable String dataset, @RequestParam(defaultValue = "100") int limit) {
        if (limit < 1 || limit > MAX_ENTRIES) {
            throw new VersionException(Code.INVALID, "The limit must be from 1 to " + MAX_ENTRIES + ".");
        }
        // An unknown dataset gives an error.
        store.head(dataset, Selector.MAIN);
        var entries = exchangeLog.entries(dataset, limit);
        var access = users.forReading(dataset);
        if (access.isAll()) {
            return entries;
        }
        // An import that failed has models without data. Only its author can see it.
        var graphs = register.models(dataset, entries.stream().flatMap(entry -> entry.models().stream()).distinct().toList());
        var user = users.current().name();
        return entries.stream().filter(entry -> entry.author().equals(user) || !entry.models().isEmpty() && entry.models().stream()
                .allMatch(model -> graphs.containsKey(model) && access.canRead(graphs.get(model).graph()))).toList();
    }

    private List<CimDatasetGraph> readArchive(InputStream in, CimXml cimXml) throws IOException {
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

    private static String message(List<CimDatasetGraph> models) {
        return "Import " + (models.size() == 1 ? models.getFirst().getModelHeader().getModel() : models.size() + " models");
    }

    /**
     * Export the working data of a context. A new model gets an identifier. If the client sends the request again, it gets the same models.
     *
     * @param graphs     the names of the graphs in the context, or null for all
     * @param difference if true, a model whose previous version is known becomes a difference model
     */
    @Needs(Right.READ)
    @GetMapping("/{dataset}/cimxml")
    void export(@PathVariable String dataset, @RequestParam(name = "graph", required = false) List<String> graphs,
                @RequestParam(defaultValue = "false") boolean difference, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        var version = Version.of(request).checkSaved();
        var context = ContextRequest.of(ContextRequest.parameters(request.getQueryString()));
        record(dataset, Type.EXPORT, version, record -> {
            export(dataset, context, graphs, difference, response, record);
            return null;
        });
    }

    /**
     * Export all models of the period of a scenario.
     *
     * @param difference if true, the archive contains a full model for the first time, and difference models from each time to the next one
     */
    // [impl->dsn~scenario-export~1]
    @Needs(Right.READ)
    @GetMapping("/{dataset}/scenario/cimxml")
    void exportScenario(@PathVariable String dataset, @RequestParam(defaultValue = "false") boolean difference,
                        HttpServletRequest request, HttpServletResponse response) throws IOException {
        var version = Version.of(request).checkSaved();
        record(dataset, Type.EXPORT, version, record -> {
            var commit = store.resolve(dataset, version.selector());
            record.commit = commit;
            var scenario = Scenarios.Scenario.of(dataset, store.graphOrEmpty(dataset, commit, Scenarios.GRAPH));
            var context = contexts.period(dataset, version.selector(), commit, scenario.start(), scenario.end());
            var access = users.forReading(dataset);
            long others = workingData.of(dataset, commit).keySet().stream().filter(access::canRead).count() - context.chosen().size();
            if (others > 0) {
                record.detail = "The archive does not contain " + others + " models of the dataset. They are outside the period, or they do not agree with the other data.";
            }
            response.setHeader(LEFT_OUT, String.valueOf(others));
            var cimXml = schemas.of(new RemoteState(store, dataset, commit));
            var files = exporter.export(dataset, context, cimXml.schemas(), null, difference, model -> check(dataset, context, model)).stream()
                    .map(model -> new File(model, model.before() == null ? null : model.before().entry(),
                            model.before() == null ? null : model.before().item().source(commit))).toList();
            files.forEach(file -> record.models.add(file.model().entry().model()));
            writeArchive(dataset, context, cimXml, files, response);
            return null;
        });
    }

    /**
     * One file of an export. The previous model is null for a full model.
     *
     * @param source the commit from which the service can read the content of the previous model
     */
    private record File(Exporter.Exported model, Register.Entry previous, UUID source) {
    }

    private void check(String dataset, Context context, Exporter.Exported model) {
        CimXml.checkFull(model.entry().headerGraph(), content(dataset, context, model));
    }

    private void export(String dataset, ContextRequest request, List<String> graphs, boolean difference,
                        HttpServletResponse response, Exchange record) throws IOException {
        var context = contexts.resolve(dataset, request);
        record.commit = context.commit();
        if (context.chosen().isEmpty()) {
            throw new VersionException(Code.NOT_FOUND, "The context contains no models.");
        }
        if (graphs != null) {
            context.requireComplete(graphs);
            for (var graph : graphs) {
                if (context.models().stream().noneMatch(name -> name.getURI().equals(graph))) {
                    throw new VersionException(Code.NOT_FOUND, "The context contains no graph " + graph + ". It contains " + context.models() + ".");
                }
            }
        }
        var cimXml = schemas.of(new RemoteState(store, dataset, context.commit()));
        // Find a problem before the register changes and before the client gets the first model.
        var models = exporter.export(dataset, context, cimXml.schemas(), graphs == null ? null : new HashSet<>(graphs),
                false, model -> check(dataset, context, model));
        var files = models.stream().map(model -> {
            var previous = difference ? exporter.previous(dataset, model.entry()) : null;
            return new File(model, previous, previous == null ? null : previous.revision());
        }).toList();
        files.forEach(file -> record.models.add(file.model().entry().model()));
        if (graphs != null && files.size() == 1) {
            // Write the document first. Then an error message is still possible.
            var document = new ByteArrayOutputStream();
            response.setHeader(HttpHeaders.ETAG, "\"" + context.commit() + "\"");
            write(dataset, context, cimXml, files.getFirst(), document);
            response.setContentType(MediaType.APPLICATION_XML_VALUE);
            attachment(response, fileName(files.getFirst()));
            document.writeTo(response.getOutputStream());
            return;
        }
        writeArchive(dataset, context, cimXml, files, response);
    }

    private void writeArchive(String dataset, Context context, CimXml cimXml, List<File> files, HttpServletResponse response) throws IOException {
        response.setHeader(HttpHeaders.ETAG, "\"" + context.commit() + "\"");
        response.setBufferSize(BYTES_BEFORE_SENDING);
        response.setContentType(ZIP);
        attachment(response, dataset + ".cimxml.zip");
        try (var zip = new ZipOutputStream(new ContentOutputStream(response.getOutputStream()))) {
            for (var file : files) {
                zip.putNextEntry(new ZipEntry(fileName(file)));
                write(dataset, context, cimXml, file, new ContentOutputStream(zip));
                zip.closeEntry();
            }
        }
    }

    private Graph content(String dataset, Context context, Exporter.Exported model) {
        return store.graphOrEmpty(dataset, model.item().source(context.commit()), model.item().data().part().model());
    }

    private void write(String dataset, Context context, CimXml cimXml, File file, OutputStream out) {
        var content = content(dataset, context, file.model());
        var previous = file.previous();
        if (previous == null) {
            cimXml.writeFull(file.model().entry().headerGraph(), content, out);
        } else {
            var from = store.graphOrEmpty(dataset, file.source(), NodeFactory.createURI(previous.graph()));
            if (file.model().before() != null && (hasBlankNode(from) || hasBlankNode(content))) {
                // A difference model cannot contain a blank node.
                cimXml.writeFull(file.model().entry().headerGraph(), content, out);
            } else {
                cimXml.writeDifference(previous.headerGraph(), from, file.model().entry().headerGraph(), content, out);
            }
        }
    }

    private static boolean hasBlankNode(Graph graph) {
        return graph.stream().anyMatch(triple -> triple.getSubject().isBlank() || triple.getObject().isBlank());
    }

    private static String fileName(File file) {
        return file.model().entry().model().replaceFirst("^urn:uuid:", "").replaceAll("[^A-Za-z0-9._-]", "_") + ".xml";
    }

    private static void attachment(HttpServletResponse response, String name) {
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + name + "\"");
    }
}
