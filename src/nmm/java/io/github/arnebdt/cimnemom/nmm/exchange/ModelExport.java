package io.github.arnebdt.cimnemom.nmm.exchange;

import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.cache.SchemaCache;
import io.github.arnebdt.cimnemom.nmm.cache.WorkingDataCache;
import io.github.arnebdt.cimnemom.nmm.context.Context;
import io.github.arnebdt.cimnemom.nmm.context.ContextRequest;
import io.github.arnebdt.cimnemom.nmm.context.Contexts;
import io.github.arnebdt.cimnemom.nmm.exchange.Exchanges.Exchange;
import io.github.arnebdt.cimnemom.nmm.model.CimXml;
import io.github.arnebdt.cimnemom.nmm.model.Scenario;
import io.github.arnebdt.cimnemom.nmm.register.Register;
import io.github.arnebdt.cimnemom.nmm.store.RemoteState;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.io.OutputStream;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.NodeFactory;
import org.springframework.stereotype.Component;

/** Writes the models of a context as CIMXML for other systems. */
// [impl->dsn~cimxml-interface~8]
@Component
public class ModelExport {

    private final Users users;
    private final StoreClient store;
    private final SchemaCache schemas;
    private final WorkingDataCache workingData;
    private final Contexts contexts;
    private final Exporter exporter;

    public ModelExport(StoreClient store, SchemaCache schemas, WorkingDataCache workingData, Contexts contexts, Exporter exporter, Users users) {
        this.users = users;
        this.store = store;
        this.schemas = schemas;
        this.workingData = workingData;
        this.contexts = contexts;
        this.exporter = exporter;
    }

    /**
     * One file of an export. The previous model is null for a full model.
     *
     * @param source the commit from which the service can read the content of the previous model
     */
    public record File(Exporter.Exported model, Register.Entry previous, UUID source) {

        public String name() {
            return model.entry().model().replaceFirst("^urn:uuid:", "").replaceAll("[^A-Za-z0-9._-]", "_") + ".xml";
        }
    }

    /**
     * The files that an export can write.
     *
     * @param leftOut the number of models of the dataset that the export does not contain
     */
    public record Prepared(String dataset, Context context, CimXml cimXml, List<File> files, long leftOut) {
    }

    /** Prepare all models of the period of a scenario. */
    // [impl->dsn~scenario-export~1]
    public Prepared scenario(String dataset, Selector selector, boolean difference, Exchange record) {
        var commit = store.resolve(dataset, selector);
        record.commit = commit;
        var scenario = Scenario.of(dataset, store.graphOrEmpty(dataset, commit, Scenario.GRAPH));
        var context = contexts.period(dataset, selector, commit, scenario.start(), scenario.end());
        var access = users.forReading(dataset);
        long others = workingData.of(dataset, commit).keySet().stream().filter(access::canRead).count() - context.chosen().size();
        if (others > 0) {
            record.detail = "The archive does not contain " + others + " models of the dataset. They are outside the period, or they do not agree with the other data.";
        }
        var cimXml = schemas.of(new RemoteState(store, dataset, commit));
        var files = exporter.export(dataset, context, cimXml.schemas(), null, difference, model -> check(dataset, context, model)).stream()
                .map(model -> new File(model, model.before() == null ? null : model.before().entry(),
                        model.before() == null ? null : model.before().item().source(commit))).toList();
        files.forEach(file -> record.models.add(file.model().entry().model()));
        return new Prepared(dataset, context, cimXml, files, others);
    }

    /**
     * Prepare the models of a context. A new model gets an identifier.
     *
     * @param graphs     the names of the graphs in the context, or null for all
     * @param difference if true, a model whose previous version is known becomes a difference model
     */
    public Prepared context(String dataset, ContextRequest request, List<String> graphs, boolean difference, Exchange record) {
        var context = contexts.resolve(dataset, request);
        record.commit = context.commit();
        if (context.chosen().isEmpty()) {
            throw new VersionException(Code.NOT_FOUND, "The context contains no models.");
        }
        if (graphs != null) {
            context.requireComplete(graphs);
            for (var graph : graphs) {
                if (context.models().stream().noneMatch(name -> name.getURI().equals(graph))) {
                    throw new VersionException(Code.NOT_FOUND, "The context contains no graph " + graph + ". It contains " + context.models() + ".");
                }
            }
        }
        var cimXml = schemas.of(new RemoteState(store, dataset, context.commit()));
        // Find a problem before the register changes and before the client gets the first model.
        var models = exporter.export(dataset, context, cimXml.schemas(), graphs == null ? null : new HashSet<>(graphs),
                false, model -> check(dataset, context, model));
        var files = models.stream().map(model -> {
            var previous = difference ? exporter.previous(dataset, model.entry()) : null;
            return new File(model, previous, previous == null ? null : previous.revision());
        }).toList();
        files.forEach(file -> record.models.add(file.model().entry().model()));
        return new Prepared(dataset, context, cimXml, files, 0);
    }

    private void check(String dataset, Context context, Exporter.Exported model) {
        CimXml.checkFull(model.entry().headerGraph(), content(dataset, context, model));
    }

    private Graph content(String dataset, Context context, Exporter.Exported model) {
        return store.graphOrEmpty(dataset, model.item().source(context.commit()), model.item().data().part().model());
    }

    public void write(Prepared prepared, File file, OutputStream out) {
        var dataset = prepared.dataset();
        var cimXml = prepared.cimXml();
        var content = content(dataset, prepared.context(), file.model());
        var previous = file.previous();
        if (previous == null) {
            cimXml.writeFull(file.model().entry().headerGraph(), content, out);
        } else {
            var from = store.graphOrEmpty(dataset, file.source(), NodeFactory.createURI(previous.graph()));
            if (file.model().before() != null && (hasBlankNode(from) || hasBlankNode(content))) {
                // A difference model cannot contain a blank node.
                cimXml.writeFull(file.model().entry().headerGraph(), content, out);
            } else {
                cimXml.writeDifference(previous.headerGraph(), from, file.model().entry().headerGraph(), content, out);
            }
        }
    }

    private static boolean hasBlankNode(Graph graph) {
        return graph.stream().anyMatch(triple -> triple.getSubject().isBlank() || triple.getObject().isBlank());
    }
}
