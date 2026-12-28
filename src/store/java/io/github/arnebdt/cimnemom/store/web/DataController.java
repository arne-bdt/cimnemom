package io.github.arnebdt.cimnemom.store.web;

import io.github.arnebdt.cimnemom.web.Access;
import io.github.arnebdt.cimnemom.web.Formats;
import eu.neverblink.jelly.convert.jena.riot.JellyLanguage;
import io.github.arnebdt.cimnemom.store.Datasets;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.DatasetState;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.store.VersionStore;
import io.github.arnebdt.cimnemom.store.query.View;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.function.BiFunction;
import java.util.stream.Stream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.riot.RDFWriter;
import org.apache.jena.riot.system.ErrorHandlerFactory;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.DatasetGraphMapLink;
import org.apache.jena.sparql.core.Quad;
import org.springframework.http.HttpHeaders;
import org.springframework.http.InvalidMediaTypeException;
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
// [impl->dsn~graph-store-interface~3]
@RestController
class DataController {

    private final Datasets datasets;

    DataController(Datasets datasets) {
        this.datasets = datasets;
    }

    /** Get one graph, or all graphs whose names have one of the prefixes. Without these parameters, get the complete dataset. */
    @GetMapping("/{dataset}/data")
    void get(@PathVariable String dataset, HttpServletRequest request, HttpServletResponse response)
            throws IOException, HttpMediaTypeNotAcceptableException {
        var store = datasets.get(dataset);
        var commit = store.resolve(Version.of(dataset, request).selector());
        var state = store.state(commit.id());
        var accept = request.getHeader(HttpHeaders.ACCEPT);
        if (request.getParameter("graph") == null && request.getParameter("default") == null) {
            var format = Formats.accept(accept, List.of(Lang.TRIG, Lang.NQUADS, Lang.JSONLD, JellyLanguage.JELLY));
            var prefixes = request.getParameterValues("prefix");
            var access = Version.access(request);
            var data = prefixes == null && access.isAll() ? state.asDataset() : select(state, prefixes, access);
            var out = Responses.start(response, Formats.mediaType(format), commit);
            RDFWriter.source(data).lang(format).output(out);
            return;
        }
        if (request.getParameter("prefix") != null) {
            throw new VersionException(Code.INVALID, "Do not use the parameter prefix with graph or default.");
        }
        var graph = graphName(request);
        var parts = Version.view(request, store).graphs(state, graph);
        if (parts.isEmpty()) {
            throw new VersionException(Code.NOT_FOUND, "There is no graph " + graph);
        }
        var format = Formats.accept(accept, List.of(Lang.TURTLE, Lang.NTRIPLES, Lang.RDFXML, Lang.JSONLD, JellyLanguage.JELLY));
        var out = Responses.start(response, Formats.mediaType(format), commit);
        RDFWriter.source(View.union(parts)).lang(format).output(out);
    }

    private static DatasetGraph select(DatasetState state, String[] prefixes, Access access) {
        var selected = new DatasetGraphMapLink(prefixes == null && access.canRead(Quad.defaultGraphIRI) ? state.graph(Quad.defaultGraphIRI) : GraphMemFactory.empty());
        state.graphNames().stream().filter(name -> prefixes == null || Stream.of(prefixes).anyMatch(name.toString()::startsWith)).filter(access::canRead)
                .forEach(name -> selected.addGraph(name, state.graph(name)));
        return selected;
    }

    @PutMapping("/{dataset}/data")
    void put(@PathVariable String dataset, HttpServletRequest request, HttpServletResponse response)
            throws IOException, HttpMediaTypeNotSupportedException {
        var graph = graphName(request);
        var content = read(request);
        change(dataset, request, response, "Replace the graph " + graph, (state, view) -> view.replace(state, graph, content));
    }

    @PostMapping("/{dataset}/data")
    void post(@PathVariable String dataset, HttpServletRequest request, HttpServletResponse response)
            throws IOException, HttpMediaTypeNotSupportedException {
        var graph = graphName(request);
        var content = read(request);
        change(dataset, request, response, "Add data to the graph " + graph, (state, view) -> {
            var changes = new Changes();
            content.find().forEach(changes.in(view.target(graph))::add);
            return changes;
        });
    }

    @DeleteMapping("/{dataset}/data")
    void delete(@PathVariable String dataset, HttpServletRequest request, HttpServletResponse response) throws IOException {
        var graph = graphName(request);
        change(dataset, request, response, "Delete the graph " + graph, (state, view) -> {
            if (view.graphs(state, graph).stream().allMatch(Graph::isEmpty)) {
                throw new VersionException(Code.NOT_FOUND, "There is no graph " + graph);
            }
            return view.delete(state, graph);
        });
    }

    private void change(String dataset, HttpServletRequest request, HttpServletResponse response, String message,
                        BiFunction<DatasetState, View, Changes> edit) throws IOException {
        var store = datasets.get(dataset);
        var view = Version.view(request, store);
        Version.of(dataset, request).change(store, message, state -> edit.apply(state, view), request, response);
    }

    private static Node graphName(HttpServletRequest request) {
        var graph = request.getParameter("graph");
        var isDefault = request.getParameter("default") != null;
        if (isDefault == (graph != null)) {
            throw new VersionException(Code.INVALID, "Use one of the parameters graph and default.");
        }
        return isDefault ? Quad.defaultGraphIRI : VersionStore.graphName(graph);
    }

    private static MediaType type(String text) throws HttpMediaTypeNotSupportedException {
        try {
            return text == null ? null : MediaType.parseMediaType(text);
        } catch (InvalidMediaTypeException e) {
            throw new HttpMediaTypeNotSupportedException(e.getMessage());
        }
    }

    static Graph read(HttpServletRequest request) throws IOException, HttpMediaTypeNotSupportedException {
        var format = Formats.input(type(request.getContentType()));
        var graph = GraphMemFactory.createDefaultGraphSameTerm();
        // Without a base, a relative IRI would contain the path of a directory of the server.
        RDFParser.source(request.getInputStream()).forceLang(format).base(request.getRequestURL().toString())
                .errorHandler(ErrorHandlerFactory.errorHandlerStd).parse(graph);
        return graph;
    }
}
