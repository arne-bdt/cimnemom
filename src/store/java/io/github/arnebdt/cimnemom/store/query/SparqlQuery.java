package io.github.arnebdt.cimnemom.store.query;

import java.io.IOException;
import java.io.OutputStream;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.apache.jena.query.Query;
import org.apache.jena.query.QueryFactory;
import org.apache.jena.query.ResultSet;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFWriter;
import org.apache.jena.riot.ResultSetMgr;
import org.apache.jena.riot.resultset.ResultSetLang;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.exec.QueryExec;

/** Executes a SPARQL query on one version of a dataset. */
// [impl->dsn~sparql-query~1]
public final class SparqlQuery {

    private final Query query;

    /** The graphs from the request replace the graphs in the query, as the SPARQL protocol tells. */
    public SparqlQuery(String text, String base, List<String> defaultGraphs, List<String> namedGraphs, Parameters parameters) {
        query = parameters.apply(QueryFactory.create(text, base));
        if (!defaultGraphs.isEmpty() || !namedGraphs.isEmpty()) {
            query.getGraphURIs().clear();
            query.getNamedGraphURIs().clear();
            defaultGraphs.forEach(query::addGraphURI);
            namedGraphs.forEach(query::addNamedGraphURI);
        }
    }

    /** The formats for the result, with the preferred format first. */
    public List<Lang> formats() {
        if (query.isConstructQuad()) {
            return List.of(Lang.TRIG, Lang.NQUADS, Lang.JSONLD);
        }
        if (query.isConstructType() || query.isDescribeType()) {
            return List.of(Lang.TURTLE, Lang.NTRIPLES, Lang.RDFXML, Lang.JSONLD);
        }
        return List.of(ResultSetLang.RS_JSON, ResultSetLang.RS_XML, ResultSetLang.RS_CSV, ResultSetLang.RS_TSV);
    }

    /**
     * Execute the query and write the result.
     *
     * @throws org.apache.jena.query.QueryCancelledException after the time limit
     */
    public void execute(DatasetGraph data, Lang format, Duration timeout, OutputStream out) throws IOException {
        var builder = QueryExec.dataset(data).query(query)
                .timeout(timeout.toMillis(), TimeUnit.MILLISECONDS);
        try (var execution = builder.build()) {
            if (query.isAskType()) {
                ResultSetMgr.write(out, execution.ask(), format);
            } else if (query.isSelectType()) {
                ResultSetMgr.write(out, ResultSet.adapt(execution.select()), format);
            } else if (query.isConstructQuad()) {
                RDFWriter.source(execution.constructDataset()).lang(format).output(out);
            } else if (query.isDescribeType()) {
                RDFWriter.source(execution.describe()).lang(format).output(out);
            } else {
                RDFWriter.source(execution.construct()).lang(format).output(out);
            }
        }
        out.flush();
    }
}
