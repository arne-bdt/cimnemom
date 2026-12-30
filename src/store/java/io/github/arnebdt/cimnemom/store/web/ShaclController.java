package io.github.arnebdt.cimnemom.store.web;

import io.github.arnebdt.cimnemom.store.query.QueryWatch;
import io.github.arnebdt.cimnemom.web.Formats;
import io.github.arnebdt.cimnemom.web.Slots;
import io.github.arnebdt.cimnemom.store.Datasets;
import io.github.arnebdt.cimnemom.store.StoreSettings;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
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
// [impl->dsn~shacl-interface~3]
@RestController
class ShaclController {

    private final Datasets datasets;
    private final StoreSettings settings;
    private final Slots slots;
    private final QueryWatch watch;

    ShaclController(Datasets datasets, StoreSettings settings, Slots slots, QueryWatch watch) {
        this.watch = watch;
        this.slots = slots;
        this.datasets = datasets;
        this.settings = settings;
    }

    /**
     * Validate data.
     *
     * @param graphs the graphs to validate together
     * @param shapes the graph of the dataset that contains the shapes, or null if the request contains the shapes
     * @param disable the IRIs of the shapes that the validator must ignore. With the parameter shapes, a client can send them as a form in the body.
     */
    @PostMapping("/{dataset}/shacl")
    void validate(@PathVariable String dataset, @RequestParam(name = "graph", required = false) List<String> graphs,
                  @RequestParam(required = false) String shapes, @RequestParam(required = false) List<String> disable,
                  HttpServletRequest request, HttpServletResponse response)
            throws IOException, HttpMediaTypeNotAcceptableException, HttpMediaTypeNotSupportedException {
        var store = datasets.get(dataset);
        var commit = store.resolve(Version.of(dataset, request).selector());
        var state = store.state(commit.id());
        var view = Version.view(request, store);
        var format = Formats.accept(request.getHeader(HttpHeaders.ACCEPT), List.of(Lang.TURTLE, Lang.NTRIPLES, Lang.RDFXML, Lang.JSONLD));
        var rules = shapes == null ? DataController.read(request) : Validation.named(state, List.of(shapes), view);
        slots.run(SparqlController.ALL, () -> watch.run(settings.queryTimeout(), () -> {
            var report = Validation.validate(rules, disable, Validation.named(state, graphs, view));
            var out = Responses.start(response, Formats.mediaType(format), commit);
            RDFWriter.source(report.getGraph()).lang(format).output(out);
            return null;
        }));
    }
}
