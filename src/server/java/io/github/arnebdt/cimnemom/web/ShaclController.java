package io.github.arnebdt.cimnemom.web;

import io.github.arnebdt.cimnemom.Datasets;
import io.github.arnebdt.cimnemom.ServerSettings;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.apache.jena.graph.Graph;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFWriter;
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
     * @param disable the IRIs of the shapes that the validator must ignore
     */
    @PostMapping("/{dataset}/shacl")
    void validate(@PathVariable String dataset, @RequestParam(required = false) String graph,
                  @RequestParam(required = false) String shapes, @RequestParam(required = false) List<String> disable,
                  HttpServletRequest request, HttpServletResponse response)
            throws IOException, HttpMediaTypeNotAcceptableException, HttpMediaTypeNotSupportedException {
        var store = datasets.get(dataset);
        var commit = store.resolve(Version.of(dataset, request).selector());
        var state = store.state(commit.id());
        var format = Formats.accept(request.getHeader(HttpHeaders.ACCEPT), List.of(Lang.TURTLE, Lang.NTRIPLES, Lang.RDFXML, Lang.JSONLD));
        Graph rules;
        if (shapes == null) {
            rules = DataController.read(request);
        } else {
            rules = Validation.named(state, shapes);
        }
        var data = graph == null ? state.asQueryDataset().getDefaultGraph() : Validation.named(state, graph);
        var report = Validation.validate(rules, disable == null ? List.of() : disable, data, settings.queryTimeout());
        var out = Responses.start(response, Formats.mediaType(format), commit);
        RDFWriter.source(report.getGraph()).lang(format).output(out);
    }
}
