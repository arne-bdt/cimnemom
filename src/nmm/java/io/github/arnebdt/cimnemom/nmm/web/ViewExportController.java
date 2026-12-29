package io.github.arnebdt.cimnemom.nmm.web;

import eu.neverblink.jelly.convert.jena.riot.JellyLanguage;
import io.github.arnebdt.cimnemom.nmm.access.Needs;
import io.github.arnebdt.cimnemom.nmm.access.Right;
import io.github.arnebdt.cimnemom.nmm.context.Context;
import io.github.arnebdt.cimnemom.nmm.context.ContextRequest;
import io.github.arnebdt.cimnemom.nmm.context.Contexts;
import io.github.arnebdt.cimnemom.nmm.exchange.InternalData;
import io.github.arnebdt.cimnemom.nmm.exchange.JsonLd;
import io.github.arnebdt.cimnemom.nmm.exchange.ParallelGzip;
import io.github.arnebdt.cimnemom.nmm.saving.SavingImports;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.version.OrderedTasks;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.web.ContentOutputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.riot.system.StreamRDFWriter;
import org.apache.jena.sparql.core.Quad;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Writes all graphs of a context into one file for a different RDF database. */
// [impl->dsn~view-export~2]
@RestController
class ViewExportController {

    private static final int BYTES_BEFORE_SENDING = 1 << 20;
    /** The approximate memory for one statement of a graph. */
    private static final long BYTES_FOR_STATEMENT = 250;

    private final Contexts contexts;
    private final StoreClient store;
    private final SavingImports imports;
    private final InternalData internalData;

    ViewExportController(Contexts contexts, StoreClient store, InternalData internalData, SavingImports imports) {
        this.imports = imports;
        this.internalData = internalData;
        this.contexts = contexts;
        this.store = store;
    }

    /**
     * @param format   jsonld or jelly
     * @param internal the internal profiles that the file contains also, or null
     */
    @Needs(Right.READ)
    @GetMapping("/{dataset}/context/data")
    void export(@PathVariable String dataset, @RequestParam String format, @RequestParam(required = false) List<String> internal, HttpServletRequest request, HttpServletResponse response) throws IOException {
        if (!format.equals("jsonld") && !format.equals("jelly")) {
            throw new VersionException(Code.INVALID, "The format must be jsonld or jelly, and not " + format);
        }
        var selected = internal == null ? List.<String>of() : internal;
        internalData.access(dataset, selected);
        var all = contexts.resolve(dataset, ContextRequest.of(ContextRequest.parameters(request.getQueryString())));
        imports.requireSaved(all.commit());
        if (all.chosen().isEmpty()) {
            throw new VersionException(Code.NOT_FOUND, "The context contains no models.");
        }
        var exported = internalData.of(dataset, all, selected);
        var context = exported.context();
        if (!exported.leftOut().isEmpty()) {
            response.setHeader(InternalData.HEADER, String.join(",", exported.leftOut()));
        }
        response.setBufferSize(BYTES_BEFORE_SENDING);
        response.setHeader(HttpHeaders.ETAG, "\"" + context.commit() + "\"");
        // The compression is a part of the file. With the header Content-Encoding, a browser would save the file without it.
        response.setContentType("application/gzip");
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + dataset + "." + format + ".gz\"");
        // After an error, the end of the file must be missing. Thus the client sees that it is not complete.
        try (var out = new ParallelGzip(new ContentOutputStream(response.getOutputStream()))) {
            if (format.equals("jsonld")) {
                var writer = new JsonLd(new ContentOutputStream(out));
                read(dataset, context, writer::write);
                writer.close();
            } else {
                var writer = StreamRDFWriter.getWriterStream(new ContentOutputStream(out), JellyLanguage.JELLY);
                writer.start();
                read(dataset, context, (name, graph) -> graph.find().forEach(triple -> writer.quad(Quad.create(name, triple))));
                writer.finish();
            }
            out.finish();
        }
    }

    /** The next graphs come from the store while the target writes a graph. */
    // [impl->dsn~parallel-export~1]
    private void read(String dataset, Context context, BiConsumer<Node, Graph> target) throws IOException {
        var information = context.information();
        information.listGraphNodes().forEachRemaining(name -> target.accept(name, information.getGraph(name)));
        try (var tasks = new OrderedTasks<Map.Entry<Node, Graph>>(entry -> entry.getValue().size() * BYTES_FOR_STATEMENT, entry -> target.accept(entry.getKey(), entry.getValue()))) {
            var sizes = store.graphs(dataset, context.commit());
            for (var item : context.chosen()) {
                var part = item.data().part();
                tasks.add(sizes.getOrDefault(part.model(), 0L) * BYTES_FOR_STATEMENT,
                        () -> store.fetch(dataset, item.source(context.commit()), part.model()), (graph, stop) -> Map.entry(part.modelInContext(), graph.get()));
            }
            tasks.finish();
        }
    }
}
