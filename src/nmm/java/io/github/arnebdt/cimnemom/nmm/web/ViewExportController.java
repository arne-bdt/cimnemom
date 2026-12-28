package io.github.arnebdt.cimnemom.nmm.web;

import eu.neverblink.jelly.convert.jena.riot.JellyLanguage;
import io.github.arnebdt.cimnemom.nmm.access.Needs;
import io.github.arnebdt.cimnemom.nmm.access.Right;
import io.github.arnebdt.cimnemom.nmm.context.ContextRequest;
import io.github.arnebdt.cimnemom.nmm.context.Contexts;
import io.github.arnebdt.cimnemom.nmm.exchange.InternalData;
import io.github.arnebdt.cimnemom.nmm.exchange.JsonLd;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.web.ContentOutputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.OutputStream;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.zip.GZIPOutputStream;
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

    private final Contexts contexts;
    private final StoreClient store;
    private final InternalData internalData;

    ViewExportController(Contexts contexts, StoreClient store, InternalData internalData) {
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
        Consumer<BiConsumer<Node, Graph>> graphs = target -> {
            var information = context.information();
            information.listGraphNodes().forEachRemaining(name -> target.accept(name, information.getGraph(name)));
            for (var item : context.chosen()) {
                var part = item.data().part();
                target.accept(part.modelInContext(), store.graphOrEmpty(dataset, item.source(context.commit()), part.model()));
            }
        };
        // After an error, the end of the file must be missing. Thus the client sees that it is not complete.
        var out = new GZIPOutputStream(new ContentOutputStream(response.getOutputStream()), 1 << 16);
        if (format.equals("jsonld")) {
            var writer = new JsonLd(new ContentOutputStream(out));
            graphs.accept(writer::write);
            writer.close();
        } else {
            jelly(graphs, new ContentOutputStream(out));
        }
        out.finish();
    }

    private static void jelly(Consumer<BiConsumer<Node, Graph>> graphs, OutputStream out) {
        var writer = StreamRDFWriter.getWriterStream(out, JellyLanguage.JELLY);
        writer.start();
        graphs.accept((name, graph) -> graph.find().forEach(triple -> writer.quad(Quad.create(name, triple))));
        writer.finish();
    }
}
