package io.github.arnebdt.cimnemom.store.web;

import io.github.arnebdt.cimnemom.web.Formats;
import eu.neverblink.jelly.convert.jena.riot.JellyLanguage;
import io.github.arnebdt.cimnemom.store.Datasets;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.DatasetState;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.store.VersionStore;
import io.github.arnebdt.cimnemom.store.query.UnionGraphs;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.function.Function;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.riot.RDFWriter;
import org.apache.jena.riot.system.ErrorHandlerFactory;
import org.apache.jena.sparql.core.Quad;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;

/** The SPARQL 1.1 graph store protocol with a parameter for the version. */
// [impl->dsn~graph-store-interface~2]
@RestController
class DataController {

    private final Datasets datasets;
    private final UnionGraphs unions;

    DataController(Datasets datasets, UnionGraphs unions) {
        this.datasets = datasets;
        this.unions = unions;
    }

    /** Get one graph. Without a graph name, get the complete dataset. */
    @GetMapping("/{dataset}/data")
    void get(@PathVariable String dataset, HttpServletRequest request, HttpServletResponse response)
            throws IOException, HttpMediaTypeNotAcceptableException {
        var store = datasets.get(dataset);
        var commit = store.resolve(Version.of(dataset, request).selector());
        var state = store.state(commit.id());
        var accept = request.getHeader(HttpHeaders.ACCEPT);
        if (request.getParameter("graph") == null && request.getParameter("default") == null) {
            var format = Formats.accept(accept, List.of(Lang.TRIG, Lang.NQUADS, Lang.JSONLD, JellyLanguage.JELLY));
            var out = Responses.start(response, Formats.mediaType(format), commit);
            RDFWriter.source(state.asDataset()).lang(format).output(out);
            return;
        }
        var graph = graphName(request);
        var parts = unions.parts(state, graph);
        if (parts.isEmpty()) {
            throw new VersionException(Code.NOT_FOUND, "There is no graph " + graph);
        }
        var format = Formats.accept(accept, List.of(Lang.TURTLE, Lang.NTRIPLES, Lang.RDFXML, Lang.JSONLD, JellyLanguage.JELLY));
        var out = Responses.start(response, Formats.mediaType(format), commit);
        RDFWriter.source(state.union(parts)).lang(format).output(out);
    }

    @PutMapping("/{dataset}/data")
    void put(@PathVariable String dataset, HttpServletRequest request, HttpServletResponse response)
            throws IOException, HttpMediaTypeNotSupportedException {
        var graph = graphName(request);
        var content = read(request);
        change(dataset, request, response, "Replace the graph " + graph, state -> unions.checked(Changes.replace(state, graph, content)));
    }

    @PostMapping("/{dataset}/data")
    void post(@PathVariable String dataset, HttpServletRequest request, HttpServletResponse response)
            throws IOException, HttpMediaTypeNotSupportedException {
        var graph = graphName(request);
        var content = read(request);
        change(dataset, request, response, "Add data to the graph " + graph, state -> {
            var changes = new Changes();
            content.find().forEach(changes.in(graph)::add);
            return unions.checked(changes);
        });
    }

    @DeleteMapping("/{dataset}/data")
    void delete(@PathVariable String dataset, HttpServletRequest request, HttpServletResponse response) throws IOException {
        var graph = graphName(request);
        change(dataset, request, response, "Delete the graph " + graph, state -> {
            var parts = unions.parts(state, graph).stream().filter(state::contains).toList();
            if (parts.isEmpty()) {
                throw new VersionException(Code.NOT_FOUND, "There is no graph " + graph);
            }
            var changes = new Changes();
            parts.forEach(part -> changes.graphs().putAll(Changes.replace(state, part, GraphMemFactory.empty()).graphs()));
            return changes;
        });
    }

    private void change(String dataset, HttpServletRequest request, HttpServletResponse response, String message,
                        Function<DatasetState, Changes> edit) throws IOException {
        Version.of(dataset, request).change(datasets.get(dataset), message, edit, request, response);
    }

    private static Node graphName(HttpServletRequest request) {
        var graph = request.getParameter("graph");
        var isDefault = request.getParameter("default") != null;
        if (isDefault == (graph != null)) {
            throw new VersionException(Code.INVALID, "Use one of the parameters graph and default.");
        }
        return isDefault ? Quad.defaultGraphIRI : VersionStore.graphName(graph);
    }

    static Graph read(HttpServletRequest request) throws IOException, HttpMediaTypeNotSupportedException {
        var type = request.getContentType();
        var format = Formats.input(type == null ? null : MediaType.parseMediaType(type));
        var graph = GraphMemFactory.createDefaultGraphSameTerm();
        // Without a base, a relative IRI would contain the path of a directory of the server.
        RDFParser.source(request.getInputStream()).forceLang(format).base(request.getRequestURL().toString())
                .errorHandler(ErrorHandlerFactory.errorHandlerStd).parse(graph);
        return graph;
    }
}
