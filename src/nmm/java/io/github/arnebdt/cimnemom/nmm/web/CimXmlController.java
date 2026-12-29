package io.github.arnebdt.cimnemom.nmm.web;

import de.soptim.opencgmes.cimxml.sparql.core.CimDatasetGraph;
import io.github.arnebdt.cimnemom.nmm.access.Needs;
import io.github.arnebdt.cimnemom.nmm.access.Right;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.context.ContextRequest;
import io.github.arnebdt.cimnemom.nmm.exchange.ChangesLeftOut;
import io.github.arnebdt.cimnemom.nmm.exchange.Differences;
import io.github.arnebdt.cimnemom.nmm.exchange.Exchanges;
import io.github.arnebdt.cimnemom.nmm.exchange.InternalData;
import io.github.arnebdt.cimnemom.nmm.exchange.ModelExport;
import io.github.arnebdt.cimnemom.nmm.exchange.ModelImport;
import io.github.arnebdt.cimnemom.nmm.model.CimXml;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.register.ExchangeLog.Type;
import io.github.arnebdt.cimnemom.nmm.register.ExchangeLog;
import io.github.arnebdt.cimnemom.nmm.register.Register;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.store.Version;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.web.ContentOutputStream;
import io.github.arnebdt.cimnemom.web.LimitedInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.ByteArrayOutputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Import and export of CIMXML files and of ZIP archives with CIMXML files. */
// [impl->dsn~cimxml-interface~12]
@RestController
class CimXmlController {

    /** The number of models that the archive of a scenario does not contain. */
    private static final String LEFT_OUT = "Cimnemom-Left-Out";
    /** The text about changes of the branch that the new data of an import does not contain. */
    private static final String CHANGES_LEFT_OUT = "Cimnemom-Changes-Left-Out";
    private static final int MAX_ENTRIES = 1000;
    private static final int MAX_NAME = 200;
    private static final int BYTES_BEFORE_SENDING = 1 << 20;

    private final Users users;
    private final StoreClient store;
    private final ModelImport imports;
    private final ModelExport exports;
    private final Exchanges exchanges;
    private final ExchangeLog exchangeLog;
    private final Register register;
    private final long maxImportBytes;

    CimXmlController(StoreClient store, ModelImport imports, ModelExport exports, Exchanges exchanges, ExchangeLog exchangeLog, Register register,
                     NmmSettings settings, Users users) {
        this.users = users;
        this.store = store;
        this.imports = imports;
        this.exports = exports;
        this.exchanges = exchanges;
        this.exchangeLog = exchangeLog;
        this.register = register;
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
    @PostMapping(path = "/{dataset}/cimxml", consumes = {"application/xml", "text/xml", "application/rdf+xml", Archives.ZIP, CimXml.JELLY})
    ResponseEntity<Commit> load(@PathVariable String dataset, @RequestParam(required = false) String mas,
                                @RequestParam(required = false) String kind,
                                @RequestParam(required = false) String shapes, @RequestParam(required = false) List<String> disable,
                                HttpServletRequest request) throws IOException {
        var version = Version.of(request);
        var imported = imports.load(dataset, version, cimXml -> {
            var in = new LimitedInputStream(request.getInputStream(), maxImportBytes);
            var type = request.getContentType();
            return Archives.isArchive(type) ? readArchive(in, cimXml)
                    : MediaType.parseMediaType(type).equalsTypeAndSubtype(MediaType.parseMediaType(CimXml.JELLY)) ? cimXml.readJelly(in) : List.of(cimXml.read(in));
        }, mas, kind, shapes, disable);
        var headers = new HttpHeaders();
        if (imported.leftOut() != null) {
            headers.set(CHANGES_LEFT_OUT, ChangesLeftOut.shorten(imported.leftOut()));
        }
        return Requests.response(dataset, imported.result(), headers);
    }

    private List<CimDatasetGraph> readArchive(InputStream in, CimXml cimXml) throws IOException {
        var models = new ArrayList<CimDatasetGraph>();
        var jelly = new ArrayList<byte[]>();
        Archives.read(in, maxImportBytes, (name, content) -> {
            if (name.endsWith(".xml")) {
                models.add(cimXml.read(content));
            } else if (name.endsWith(".jelly")) {
                jelly.add(content.readAllBytes());
            }
        });
        // [impl->dsn~jelly-import~2]
        jelly.parallelStream().map(content -> cimXml.readJelly(new ByteArrayInputStream(content))).toList().forEach(models::addAll);
        if (models.isEmpty()) {
            throw new VersionException(Code.INVALID, "The archive contains no XML document and no Jelly document.");
        }
        return models;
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
        return visible(dataset, exchangeLog.entries(dataset, limit));
    }

    /** The entries that the user can see. */
    private List<ExchangeLog.Entry> visible(String dataset, List<ExchangeLog.Entry> entries) {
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

    private ExchangeLog.Entry exchange(String dataset, long id) {
        // An unknown dataset gives an error.
        store.head(dataset, Selector.MAIN);
        // A failed export did not arrive.
        return visible(dataset, exchangeLog.find(dataset, id).stream().toList()).stream().filter(entry -> entry.result() != ExchangeLog.Result.FAILED).findFirst()
                .orElseThrow(() -> new VersionException(Code.NOT_FOUND, "The exchange log contains no successful exchange " + id + "."));
    }

    /**
     * Export the working data of a context. A new model gets an identifier. If the client sends the request again, it gets the same models.
     *
     * @param graphs     the names of the graphs in the context, or null for all
     * @param difference if true, a model whose previous version is known becomes a difference model
     * @param base       the exchanged models that the receiver has
     * @param exchange   the number of the last exchange after which the receiver had the same data
     * @param receiver   the system or the organization that gets the export. The exchange log contains it.
     * @param until      the last scenario time of an export with more than one time, or null
     * @param internal   the internal profiles that the export contains also, or null
     */
    @Needs(Right.READ)
    @GetMapping("/{dataset}/cimxml")
    void export(@PathVariable String dataset, @RequestParam(name = "graph", required = false) List<String> graphs,
                @RequestParam(defaultValue = "false") boolean difference, @RequestParam(required = false) List<String> base,
                @RequestParam(required = false) Long exchange, @RequestParam(required = false) String receiver, @RequestParam(required = false) String until,
                @RequestParam(required = false) List<String> internal, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        var version = Version.of(request).checkSaved();
        var context = ContextRequest.of(ContextRequest.parameters(request.getQueryString()));
        if ((base != null || exchange != null) && !difference || base != null && exchange != null) {
            throw new VersionException(Code.INVALID, "Only one of the parameters base and exchange is possible, and it needs difference=true.");
        }
        var name = receiver == null || receiver.isBlank() ? null : receiver.strip();
        if (name != null && name.length() > MAX_NAME) {
            throw new VersionException(Code.INVALID, "The name of the receiver must not have more than " + MAX_NAME + " characters.");
        }
        var content = new ModelExport.Content(difference, base == null ? List.of() : base, name, exchange == null ? null : exchange(dataset, exchange), internal == null ? Set.of() : Set.copyOf(internal));
        if (until != null && graphs != null) {
            throw new VersionException(Code.INVALID, "Use only one of the parameters until and graph.");
        }
        exchanges.record(dataset, Type.EXPORT, version.info().author(), record -> {
            record.setReceiver(name);
            if (until != null) {
                var prepared = exports.period(dataset, context, Part.parseTime(until), content, record);
                tellLeftOut(prepared, response);
                writeArchive(prepared, response);
                return null;
            }
            var prepared = exports.context(dataset, context, graphs, content, record);
            tellLeftOut(prepared, response);
            if (graphs != null && prepared.files().size() == 1) {
                writeDocument(prepared, response);
            } else {
                writeArchive(prepared, response);
            }
            return null;
        });
    }

    /**
     * Export all models of the period of a scenario.
     *
     * @param difference if true, the archive contains a full model for the first time, and difference models for the later times
     * @param from       previous or first: the time from which each difference starts. Without it, this is the time before.
     * @param internal   the internal profiles that the archive contains also, or null
     */
    // [impl->dsn~scenario-export~3]
    @Needs(Right.READ)
    @GetMapping("/{dataset}/scenario/cimxml")
    void exportScenario(@PathVariable String dataset, @RequestParam(defaultValue = "false") boolean difference, @RequestParam(required = false) String from,
                        @RequestParam(required = false) List<String> internal, HttpServletRequest request, HttpServletResponse response) throws IOException {
        var version = Version.of(request).checkSaved();
        var differences = Differences.parse(difference, from);
        exchanges.record(dataset, Type.EXPORT, version.info().author(), record -> {
            var prepared = exports.scenario(dataset, version.selector(), differences, internal == null ? Set.of() : Set.copyOf(internal), record);
            tellLeftOut(prepared, response);
            writeArchive(prepared, response);
            return null;
        });
    }

    private static void tellLeftOut(ModelExport.Prepared prepared, HttpServletResponse response) {
        response.setHeader(LEFT_OUT, String.valueOf(prepared.leftOut()));
        if (!prepared.internal().isEmpty()) {
            response.setHeader(InternalData.HEADER, String.join(",", prepared.internal()));
        }
    }

    /** Write the document first. Then an error message is still possible. */
    private void writeDocument(ModelExport.Prepared prepared, HttpServletResponse response) throws IOException {
        var file = prepared.files().getFirst();
        var document = new ByteArrayOutputStream();
        response.setHeader(HttpHeaders.ETAG, "\"" + prepared.context().commit() + "\"");
        exports.write(prepared, file, document);
        response.setContentType(MediaType.APPLICATION_XML_VALUE);
        attachment(response, file.name());
        document.writeTo(response.getOutputStream());
    }

    private void writeArchive(ModelExport.Prepared prepared, HttpServletResponse response) throws IOException {
        response.setHeader(HttpHeaders.ETAG, "\"" + prepared.context().commit() + "\"");
        if (prepared.files().isEmpty()) {
            response.setStatus(HttpServletResponse.SC_NO_CONTENT);
            return;
        }
        response.setBufferSize(BYTES_BEFORE_SENDING);
        response.setContentType(Archives.ZIP);
        attachment(response, prepared.dataset() + ".cimxml.zip");
        exports.writeArchive(prepared, new ContentOutputStream(response.getOutputStream()));
    }

    private static void attachment(HttpServletResponse response, String name) {
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + name + "\"");
    }
}
