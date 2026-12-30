package io.github.arnebdt.cimnemom.nmm.web;

import de.soptim.opencgmes.cimvocabcheck.core.SparqlValidationAnnotation;
import io.github.arnebdt.cimnemom.nmm.access.Needs;
import io.github.arnebdt.cimnemom.nmm.access.Right;
import io.github.arnebdt.cimnemom.nmm.cache.SchemaCache;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.store.RemoteState;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.store.Version;
import io.github.arnebdt.cimnemom.text.SparqlTexts;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Locale;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Compares the classes and properties of a query with the schemas of a dataset. OpenCGMES does the work. */
// [impl->dsn~vocabulary-check~2]
@RestController
class VocabularyController {

    /** @param isValid true if there is no finding with the severity "error" */
    record Report(boolean isValid, List<Finding> findings) {
    }

    /**
     * @param line the line in the query, or null
     * @param term the class or the property, or null
     */
    record Finding(String severity, String code, String message, Integer line, Integer column, String term) {

        static Finding of(SparqlValidationAnnotation annotation) {
            return new Finding(annotation.severity().name().toLowerCase(Locale.ROOT), annotation.code().name().toLowerCase(Locale.ROOT), annotation.message(),
                    annotation.line(), annotation.column(), annotation.term() == null ? null : annotation.term().toString());
        }
    }

    private final StoreClient store;
    private final SchemaCache schemas;
    private final long maxSize;

    VocabularyController(StoreClient store, SchemaCache schemas, NmmSettings settings) {
        this.maxSize = settings.maxCheckSize().toBytes();
        this.store = store;
        this.schemas = schemas;
    }

    /** Examine a query or an update. The service does not execute it. */
    @Needs(Right.READ)
    @PostMapping(path = "/{dataset}/vocabulary-check", consumes = {"application/sparql-query", "application/sparql-update"})
    ResponseEntity<Report> check(@PathVariable String dataset, @RequestBody String sparql, HttpServletRequest request) {
        // The time for the check grows with the square of the size, and nobody can stop it.
        if (sparql.length() > maxSize) {
            throw new VersionException(Code.TOO_LARGE, "The query for the vocabulary check has more than " + maxSize + " characters. Divide it, or ask the operator to change the limit "
                    + "(nmm.max-check-size).");
        }
        SparqlTexts.examine(sparql);
        var state = new RemoteState(store, dataset, store.resolve(dataset, Version.of(request).selector()));
        var known = schemas.of(state).schemas();
        if (known.isEmpty()) {
            throw new VersionException(Code.MODEL_CONFLICT, "The dataset has no schemas. Send the RDFS files to the path schemas first.");
        }
        // The schemas do not contain the names that this service uses in the graph cgmes:context.
        var findings = known.vocabulary().validateSparql(sparql).annotations().stream().map(Finding::of)
                .filter(finding -> finding.term() == null || !finding.term().startsWith(WorkingData.NS)).distinct().toList();
        return ResponseEntity.ok().eTag("\"" + state.commit() + "\"")
                .body(new Report(findings.stream().noneMatch(finding -> finding.severity().equals("error")), findings));
    }
}
