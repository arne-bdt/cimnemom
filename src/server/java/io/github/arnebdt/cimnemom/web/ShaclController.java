package io.github.arnebdt.cimnemom.web;

import io.github.arnebdt.cimnemom.Datasets;
import io.github.arnebdt.cimnemom.ServerSettings;
import io.github.arnebdt.cimnemom.version.DatasetState;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionStore;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.apache.jena.graph.Graph;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFWriter;
import org.apache.jena.shacl.ShaclException;
import org.apache.jena.shacl.ShaclValidator;
import org.apache.jena.shacl.ValidationReport;
import org.springframework.http.HttpHeaders;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Validation of one version with SHACL. */
// [impl->dsn~shacl-interface~1]
@RestController
class ShaclController {

    private final Datasets datasets;
    private final ServerSettings settings;

    ShaclController(Datasets datasets, ServerSettings settings) {
        this.datasets = datasets;
        this.settings = settings;
    }

    /**
     * Validate data.
     *
     * @param graph  the graph to validate, or null for all graphs together
     * @param shapes the graph of the dataset that contains the shapes, or null if the request contains the shapes
     */
    @PostMapping("/{dataset}/shacl")
    void validate(@PathVariable String dataset, @RequestParam(required = false) String graph,
                  @RequestParam(required = false) String shapes, HttpServletRequest request, HttpServletResponse response)
            throws IOException, HttpMediaTypeNotAcceptableException, HttpMediaTypeNotSupportedException {
        var store = datasets.get(dataset);
        var commit = store.resolve(Version.of(dataset, request).selector());
        var state = store.state(commit.id());
        var format = Formats.accept(request.getHeader(HttpHeaders.ACCEPT), List.of(Lang.TURTLE, Lang.NTRIPLES, Lang.RDFXML, Lang.JSONLD));
        Graph rules;
        if (shapes == null) {
            rules = DataController.read(request);
        } else {
            rules = named(state, shapes);
        }
        var data = graph == null ? state.asQueryDataset().getDefaultGraph() : named(state, graph);
        var report = validate(rules, new TimeLimitedGraph(data, settings.queryTimeout()));
        var out = Responses.start(response, Formats.mediaType(format), commit);
        RDFWriter.source(report.getGraph()).lang(format).output(out);
    }

    private static ValidationReport validate(Graph rules, Graph data) {
        try {
            var shapes = ShaclValidator.get().parse(rules);
            // Without shapes, each dataset conforms. This is not the answer that the client expects.
            if (shapes.isEmpty()) {
                throw new VersionException(Code.INVALID, "There are no shapes. Send them in the request, or use the parameter shapes.");
            }
            return ShaclValidator.get().validate(shapes, data);
        } catch (ShaclException e) {
            throw new VersionException(Code.INVALID, "The shapes are not correct: " + e.getMessage());
        }
    }

    private static Graph named(DatasetState state, String name) {
        var graph = VersionStore.graphName(name);
        if (!state.contains(graph)) {
            throw new VersionException(Code.NOT_FOUND, "There is no graph " + graph);
        }
        return state.graph(graph);
    }
}
