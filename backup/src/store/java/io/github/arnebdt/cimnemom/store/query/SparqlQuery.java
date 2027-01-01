package io.github.arnebdt.cimnemom.store.query;

import eu.neverblink.jelly.convert.jena.riot.JellyLanguage;
import eu.neverblink.jelly.convert.jena.sparql.JellySparqlLanguage;
import io.github.arnebdt.cimnemom.text.SparqlTexts;
import io.github.arnebdt.cimnemom.version.ReadOnlyDataset;
import io.github.arnebdt.cimnemom.web.RecentTexts;
import java.io.IOException;
import java.io.OutputStream;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.query.Query;
import org.apache.jena.query.ResultSet;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFWriter;
import org.apache.jena.riot.ResultSetMgr;
import org.apache.jena.riot.resultset.ResultSetLang;
import org.apache.jena.shared.impl.PrefixMappingImpl;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.DatasetGraphMapLink;
import org.apache.jena.sparql.core.Quad;
import org.apache.jena.sparql.exec.QueryExec;

/** Executes a SPARQL query on one version of a dataset. */
// [impl->dsn~sparql-query~1]
public final class SparqlQuery {

    /** The calls of these functions have different results. */
    private static final Pattern CHANGING = Pattern.compile("(?i)\\b(NOW|RAND|UUID|STRUUID)\\s*\\(|ARQ/function");
    /** The call of a function with an IRI. */
    private static final Pattern FUNCTION = Pattern.compile(">\\s*\\(");
    private static final RecentTexts<Parsed> RECENT = new RecentTexts<>(1 << 21);

    /** A query that the server read. Nobody can change it, because more than one request can use it. */
    // [impl->dsn~query-cache~1]
    private record Parsed(Query query, boolean isRepeatable, boolean isReusable) {

        static Parsed of(String text, String base) {
            // An address contains no space.
            var kept = RECENT.get(base + " " + text, key -> parse(text, base));
            return kept.isReusable ? kept : parse(text, base);
        }

        private static Parsed parse(String text, String base) {
            var query = SparqlTexts.query(text, base);
            var normal = query.cloneQuery();
            normal.setPrefixMapping(new PrefixMappingImpl());
            var full = normal.serialize();
            // Jena keeps the implementation of such a function in the query. Thus two threads cannot use the query.
            return new Parsed(query, !CHANGING.matcher(full).find(), !FUNCTION.matcher(full).find());
        }
    }

    private final Query query;
    private final boolean isRepeatable;

    /** The graphs from the request replace the graphs in the query, as the SPARQL protocol tells. */
    public SparqlQuery(String text, String base, List<String> defaultGraphs, List<String> namedGraphs, Parameters parameters) {
        var parsed = Parsed.of(text, base);
        isRepeatable = parsed.isRepeatable();
        query = parameters.apply(parsed.query().cloneQuery());
        if (!defaultGraphs.isEmpty() || !namedGraphs.isEmpty()) {
            query.getGraphURIs().clear();
            query.getNamedGraphURIs().clear();
            defaultGraphs.forEach(query::addGraphURI);
            namedGraphs.forEach(query::addNamedGraphURI);
        }
    }

    /** Test if the query has the same result each time, for the same data. */
    public boolean isRepeatable() {
        return isRepeatable;
    }

    /** The formats for the result, with the preferred format first. */
    // [impl->dsn~jelly-results~1]
    public List<Lang> formats() {
        if (query.isConstructQuad()) {
            return List.of(Lang.TRIG, Lang.NQUADS, Lang.JSONLD, JellyLanguage.JELLY);
        }
        if (query.isConstructType() || query.isDescribeType()) {
            return List.of(Lang.TURTLE, Lang.NTRIPLES, Lang.RDFXML, Lang.JSONLD, JellyLanguage.JELLY);
        }
        return List.of(ResultSetLang.RS_JSON, ResultSetLang.RS_XML, ResultSetLang.RS_CSV, ResultSetLang.RS_TSV, JellySparqlLanguage.JELLY_SPARQL);
    }

    /** The dataset with only the selected graphs. The union of Jena is slow, because it keeps all results of a search to find equal ones. */
    // [impl->dsn~sparql-query~1]
    private DatasetGraph selected(DatasetGraph data) {
        var parts = query.getGraphURIs().stream().distinct().map(NodeFactory::createURI)
                .map(name -> Quad.isDefaultGraph(name) ? data.getDefaultGraph() : Quad.isUnionGraph(name) ? data.getUnionGraph() : data.getGraph(name)).toList();
        var result = new DatasetGraphMapLink(parts.isEmpty() ? Graph.emptyGraph : View.union(parts));
        query.getNamedGraphURIs().stream().distinct().map(NodeFactory::createURI).filter(data::containsGraph)
                .forEach(name -> result.addGraph(name, data.getGraph(name)));
        return new ReadOnlyDataset(result);
    }

    /**
     * Execute the query and write the result.
     *
     * @throws org.apache.jena.query.QueryCancelledException after the time limit
     */
    public void execute(DatasetGraph data, Lang format, Duration timeout, OutputStream out) throws IOException {
        var plain = query;
        var selected = data;
        if (query.hasDatasetDescription()) {
            selected = selected(data);
            plain = query.cloneQuery();
            plain.getGraphURIs().clear();
            plain.getNamedGraphURIs().clear();
        }
        var builder = QueryExec.dataset(selected).query(plain)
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
                var graph = GraphMemFactory.createDefaultGraphSameTerm();
                var work = QueryWatch.work();
                execution.constructTriples().forEachRemaining(triple -> {
                    work.keep(triple);
                    graph.add(triple);
                });
                graph.getPrefixMapping().setNsPrefixes(query.getPrefixMapping());
                RDFWriter.source(graph).lang(format).output(out);
            }
        }
        out.flush();
    }
}
