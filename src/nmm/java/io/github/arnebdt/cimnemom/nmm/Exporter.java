package io.github.arnebdt.cimnemom.nmm;

import io.github.arnebdt.cimnemom.data.Database.DatabaseException;
import io.github.arnebdt.cimnemom.nmm.Context.Chosen;
import io.github.arnebdt.cimnemom.version.Uuid7;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.springframework.stereotype.Component;

/** Gives identifiers and headers to the working data of a context. */
// [impl->dsn~model-export~1]
@Component
class Exporter {

    private static final int MAX_ATTEMPTS = 10;

    /**
     * One model of an export.
     *
     * @param isNew true if the register does not contain the model
     */
    record Exported(Chosen item, Register.Entry entry, boolean isNew) {
    }

    private final Register register;

    Exporter(Register register) {
        this.register = register;
    }

    /**
     * Select the models of an export, and register new models.
     *
     * @param schemas the schemas of the dataset. They supply the datatype of the version.
     * @param graphs  the names of the graphs in the context that the client wants, or null for all
     * @param check   examines each model. If it fails, the register does not change.
     */
    List<Exported> export(String dataset, Context context, Schemas schemas, Set<String> graphs, Consumer<Exported> check) {
        for (int attempt = 1; ; attempt++) {
            var models = prepare(dataset, context, schemas);
            var selected = select(models, graphs);
            selected.forEach(check);
            var entries = selected.stream().filter(Exported::isNew).map(Exported::entry).toList();
            try {
                if (!entries.isEmpty()) {
                    register.add(dataset, entries);
                }
                return selected;
            } catch (DatabaseException e) {
                // A different server exported the same data at the same time. Use its identifier.
                if (!e.isDuplicate() || attempt == MAX_ATTEMPTS) {
                    throw e;
                }
            }
        }
    }

    /** The context contains the data that others use first. Thus the identifiers of the dependencies are always known. */
    private Map<Node, Exported> prepare(String dataset, Context context, Schemas schemas) {
        var now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        var history = new HashMap<String, List<Register.Entry>>();
        register.graphs(dataset, context.chosen().stream().map(item -> item.data().part().model().getURI()).toList())
                .forEach(entry -> history.computeIfAbsent(entry.graph(), graph -> new ArrayList<>()).add(entry));
        var models = new LinkedHashMap<Node, Exported>();
        for (var item : context.chosen()) {
            var data = item.data();
            var graph = data.part().model();
            var dependencies = new TreeSet<String>();
            data.links().forEach(link -> {
                if (models.containsKey(link.graph())) {
                    dependencies.add(models.get(link.graph()).entry().model());
                }
            });
            data.missing().forEach(id -> dependencies.add(arrived(dataset, id, models)));
            var old = history.getOrDefault(graph.getURI(), List.of());
            var same = old.stream().filter(entry -> entry.revision().equals(data.revision()))
                    .filter(entry -> new HashSet<>(entry.values(form -> form.dependency)).equals(dependencies)).findFirst();
            models.put(graph, same.map(entry -> new Exported(item, entry, false))
                    .orElseGet(() -> new Exported(item, create(data, schemas, dependencies, old, now), true)));
        }
        return models;
    }

    /** A model that was missing during the import is possibly a part of the context now. */
    private String arrived(String dataset, String id, Map<Node, Exported> models) {
        var entry = register.models(dataset, List.of(id)).get(id);
        var exported = entry == null ? null : models.get(NodeFactory.createURI(entry.graph()));
        return exported == null ? id : exported.entry().model();
    }

    private static Register.Entry create(WorkingData data, Schemas schemas, Collection<String> dependencies, List<Register.Entry> old, Instant now) {
        var form = data.form();
        var identifier = Uuid7.create(now).toString();
        var model = NodeFactory.createURI("urn:uuid:" + identifier);
        var header = data.newHeader(model);
        // The version with the highest number is the previous one, also if a different branch exported it.
        Register.Entry previous = null;
        for (var entry : old) {
            if (previous == null || ModelHeaders.compareVersions(entry.version(), previous.version()) > 0) {
                previous = entry;
            }
        }
        boolean isDataset = form == HeaderForm.DATASET;
        var version = previous == null || previous.version() == null ? isDataset ? "1.0.0" : "1" : ModelHeaders.nextVersion(previous.version());
        header.add(HeaderForm.withDatatype(Triple.create(model, form.version, NodeFactory.createLiteralString(version)), schemas.datatype(form.version)));
        header.add(model, form.created, form.createdAt(now.truncatedTo(ChronoUnit.SECONDS).toString()));
        if (isDataset) {
            header.add(model, HeaderForm.IDENTIFIER, NodeFactory.createLiteralString(identifier));
        }
        if (previous != null) {
            header.add(model, form.previous, previous.node());
        }
        dependencies.forEach(id -> header.add(model, form.dependency, NodeFactory.createURI(id)));
        return Register.Entry.of(model, data.part(), data.revision(), now, ExchangeLog.Type.EXPORT, header);
    }

    /** A selected model can need new models. The receiver does not know them, thus the export contains them also. */
    private static List<Exported> select(Map<Node, Exported> models, Set<String> graphs) {
        if (graphs == null) {
            return List.copyOf(models.values());
        }
        var selected = new LinkedHashSet<Node>();
        var next = new ArrayDeque<Node>();
        models.forEach((graph, model) -> {
            if (graphs.contains(model.item().data().part().modelInContext().getURI())) {
                selected.add(graph);
                next.add(graph);
            }
        });
        while (!next.isEmpty()) {
            for (var link : models.get(next.pop()).item().data().links()) {
                if (models.containsKey(link.graph()) && models.get(link.graph()).isNew() && selected.add(link.graph())) {
                    next.add(link.graph());
                }
            }
        }
        return models.entrySet().stream().filter(entry -> selected.contains(entry.getKey())).map(Map.Entry::getValue).toList();
    }

    /** The previous exchanged model, if the server knows it. */
    Register.Entry previous(String dataset, Register.Entry entry) {
        return register.models(dataset, entry.values(form -> form.previous)).values().stream()
                .filter(other -> other.graph().equals(entry.graph())).findFirst().orElse(null);
    }
}
