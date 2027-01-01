package io.github.arnebdt.cimnemom.nmm.exchange;

import io.github.arnebdt.cimnemom.nmm.access.DatasetTypes;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.cache.SchemaCache;
import io.github.arnebdt.cimnemom.nmm.cache.WorkingDataCache;
import io.github.arnebdt.cimnemom.nmm.context.Context;
import io.github.arnebdt.cimnemom.nmm.context.ContextRequest;
import io.github.arnebdt.cimnemom.nmm.context.Contexts;
import io.github.arnebdt.cimnemom.nmm.exchange.Exchanges.Exchange;
import io.github.arnebdt.cimnemom.nmm.model.CimXml;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.Study;
import io.github.arnebdt.cimnemom.nmm.register.ExchangeLog;
import io.github.arnebdt.cimnemom.nmm.register.LastExchanged;
import io.github.arnebdt.cimnemom.nmm.register.Register;
import io.github.arnebdt.cimnemom.nmm.saving.SavingImports;
import io.github.arnebdt.cimnemom.nmm.store.RemoteState;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.version.OrderedTasks;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.springframework.stereotype.Component;

/** Writes the models of a context as CIMXML for other systems. */
// [impl->dsn~cimxml-interface~17]
@Component
public class ModelExport {

    /** The approximate memory for the work with one statement, measured with SSH and EQ. A graph alone needs 220 bytes. */
    private static final int BYTES_FOR_CHECK = 250;
    private static final int BYTES_FOR_FULL = 400;
    private static final int BYTES_FOR_DIFFERENCE = 500;

    private final Users users;
    private final StoreClient store;
    private final SavingImports imports;
    private final SchemaCache schemas;
    private final WorkingDataCache workingData;
    private final Contexts contexts;
    private final Exporter exporter;
    private final ExchangeLog log;
    private final InternalData internal;
    private final DatasetTypes types;

    public ModelExport(StoreClient store, SchemaCache schemas, WorkingDataCache workingData, Contexts contexts, Exporter exporter, ExchangeLog log, Users users, InternalData internal,
                       SavingImports imports, DatasetTypes types) {
        this.types = types;
        this.imports = imports;
        this.internal = internal;
        this.log = log;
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

        /** A person must see the content of a file in its name, for example 20260101T003000Z_north.example_SSH_001.xml. */
        // [impl->dsn~export-file-names~2]
        public String name() {
            var part = Part.of(NodeFactory.createURI(model.entry().graph())).orElseThrow();
            var version = model.entry().version();
            var words = Stream.of(Part.time(model.entry().scenarioTime()), part.owner(), part.profile(), part.kind() == Part.Kind.GRID ? "" : part.kind().name().toLowerCase(Locale.ROOT),
                    // Without a version, only the identifier makes the name unique.
                    version == null ? model.entry().model().replaceFirst("^urn:uuid:", "") : version.matches("\\d{1,2}") ? "0".repeat(3 - version.length()) + version : version);
            return words.filter(word -> !word.isEmpty()).map(word -> word.replaceAll("[^A-Za-z0-9._-]", "-")).collect(Collectors.joining("_")) + ".xml";
        }
    }

    /**
     * What an export contains.
     *
     * @param isDifference if true, a model with a known earlier version becomes a difference model
     * @param bases        the exchanged models that the receiver has
     * @param receiver     the name of the receiver, or null. Without bases, a difference starts from the models that this receiver got before. Without a
     *                     receiver, it starts from the last exchanged model.
     * @param exchange     the last import or export after which the receiver had the same data, or null
     * @param internal     the internal profiles that the user selected
     */
    public record Content(boolean isDifference, List<String> bases, String receiver, ExchangeLog.Entry exchange, Set<String> internal) {
    }

    /**
     * The files that an export can write.
     *
     * @param files   the files. The list is empty if the receiver has all data.
     * @param leftOut the number of models of the dataset that the export does not contain. It does not include internal data.
     * @param internal the internal profiles that the export does not contain
     */
    public record Prepared(String dataset, Context context, CimXml cimXml, List<File> files, long leftOut, List<String> internal) {
    }

    /** Prepare all models of the period of a study. */
    // [impl->dsn~study-export~5]
    public Prepared study(String dataset, Selector selector, Differences differences, Set<String> selected, Exchange record) {
        var access = internal.access(dataset, selected);
        var commit = store.resolve(dataset, selector);
        imports.requireSaved(commit);
        record.commit = commit;
        var study = Study.of(dataset, store.graphOrEmpty(dataset, commit, Study.GRAPH));
        var exported = internal.of(dataset, contexts.period(dataset, selector, commit, List.of(), study.start(), study.end()), selected);
        var context = exported.context();
        long others = workingData.of(dataset, commit).keySet().stream().filter(access::canRead).count() - context.chosen().size();
        if (others > 0) {
            record.detail = "The archive does not contain " + others + " models of the dataset. They are outside the period, or they do not agree with the other data.";
        }
        var cimXml = schemas.of(new RemoteState(store, dataset, commit));
        var files = exporter.export(dataset, context, cimXml.schemas(), new Exporter.Times(null, study.start()), null, differences, models -> check(dataset, context, models.stream().map(model -> new File(model, null, null)).toList())).stream()
                .map(model -> new File(model, model.before() == null ? null : model.before().entry(),
                        model.before() == null ? null : model.before().item().source(commit))).toList();
        files.forEach(file -> record.models.add(file.model().entry().model()));
        return new Prepared(dataset, context, cimXml, files, others, exported.leftOut());
    }

    /**
     * Prepare the models of all contexts from the scenario time of the request until a different time.
     *
     * @param until      the last scenario time
     * @param content which models are complete, and which ones are differences
     */
    // [impl->dsn~period-export~2]
    public Prepared period(String dataset, ContextRequest request, Instant until, Content content, Exchange record) {
        if (request.scenarioTime() == null || request.start() != null || request.version() != null || request.scenarioTime().isAfter(until)) {
            throw new VersionException(Code.INVALID, "The parameter until needs an earlier scenarioTime, and it does not operate with start, version or model.");
        }
        if (types.hasNoTimes(dataset)) {
            throw new VersionException(Code.INVALID, "Master data has no times, thus the parameter until is not possible. Export it without this parameter, or export a period from a study.");
        }
        var commit = store.resolve(dataset, request.selector());
        imports.requireSaved(commit);
        record.commit = commit;
        var access = internal.access(dataset, content.internal());
        var exported = internal.of(dataset, contexts.period(dataset, request.selector(), commit, request.authorities(), request.scenarioTime(), until.plusMillis(1)), content.internal());
        var context = exported.context();
        var names = context.chosen().stream().map(item -> item.data().part().model()).collect(Collectors.toSet());
        // A result that does not agree with its inputs is the usual reason.
        long others = workingData.of(dataset, commit).values().stream().filter(data -> data.part().kind() == Part.Kind.GRID && access.canRead(data.part().model())
                && !names.contains(data.part().model()) && (request.authorities().isEmpty() || request.authorities().contains(data.authority()))
                && data.start() != null && !data.start().isBefore(request.scenarioTime()) && !data.start().isAfter(until)).count();
        if (others > 0) {
            record.detail = "The archive does not contain " + others + " models of the period, because they do not agree with the other data.";
        }
        return prepare(dataset, exported, null, null, content, record, others);
    }

    /**
     * Prepare the models of a context. A new model gets an identifier.
     *
     * @param graphs     the names of the graphs in the context, or null for all
     * @param content    which models are complete, and which ones are differences
     */
    public Prepared context(String dataset, ContextRequest request, List<String> graphs, Content content, Exchange record) {
        internal.access(dataset, content.internal());
        var all = contexts.resolve(dataset, request);
        imports.requireSaved(all.commit());
        record.commit = all.commit();
        if (all.chosen().isEmpty()) {
            throw new VersionException(Code.NOT_FOUND, "The context contains no models.");
        }
        // The name of a graph is also a selection. But another selected graph must not bring internal data with it.
        var selected = new HashSet<>(content.internal());
        all.chosen().stream().map(item -> item.data().part()).filter(part -> graphs != null && graphs.contains(part.modelInContext().getURI())).forEach(part -> selected.add(part.profile()));
        var exported = internal.of(dataset, all, selected);
        var context = exported.context();
        if (graphs != null) {
            context.requireComplete(graphs);
            for (var graph : graphs) {
                if (context.models().stream().noneMatch(name -> name.getURI().equals(graph))) {
                    throw new VersionException(Code.NOT_FOUND, "The context contains no graph " + graph + ". It contains " + context.models() + ".");
                }
            }
        }
        long others = graphs == null ? context.leftOut().size() : 0;
        if (others > 0) {
            record.detail = "The archive does not contain " + others + " models of the context, because they do not agree with the other data.";
        }
        return prepare(dataset, graphs == null ? exported : new InternalData.Exported(context, List.of()), request.scenarioTime(), graphs, content, record, others);
    }

    /** The models of the receiver, with the names of their graphs. The user must be able to read them. */
    // [impl->dsn~difference-model-export~7]
    private Map<String, Register.Entry> bases(String dataset, List<String> models) {
        var known = exporter.models(dataset, models);
        var access = users.forReading(dataset);
        var result = new HashMap<String, Register.Entry>();
        for (var model : models) {
            var entry = known.get(model);
            if (entry == null || !access.canRead(entry.graph())) {
                throw new VersionException(Code.NOT_FOUND, "The server does not know the exchanged model " + model + ".");
            }
            var other = result.putIfAbsent(entry.graph(), entry);
            if (other != null && !other.model().equals(model)) {
                throw new VersionException(Code.INVALID, "The models " + other.model() + " and " + model + " are versions of the same data. Use only one of them as a base.");
            }
        }
        return result;
    }

    /** The last model of each graph that the receiver has, as the exchange log tells. */
    // [impl->dsn~receivers~1]
    private Map<String, Register.Entry> received(String dataset, Content content, List<String> graphs) {
        var versions = exporter.versions(dataset, graphs).stream().collect(Collectors.toMap(Register.Entry::model, Function.identity(), (one, other) -> one));
        var exchange = content.exchange();
        var receiver = exchange == null ? content.receiver() : exchange.receiver();
        var last = new HashMap<String, Register.Entry>();
        if (receiver == null) {
            // An archive can contain more than one version of the same data.
            exchange.models().stream().map(versions::get).filter(Objects::nonNull)
                    .forEach(entry -> last.merge(entry.graph(), entry, (one, other) -> LastExchanged.compare(one, other) >= 0 ? one : other));
        } else {
            log.sent(dataset, receiver, versions.keySet(), exchange == null ? Long.MAX_VALUE : exchange.id()).forEach(model -> last.putIfAbsent(versions.get(model).graph(), versions.get(model)));
        }
        return exporter.models(dataset, last.values().stream().map(Register.Entry::model).toList()).values().stream().collect(Collectors.toMap(Register.Entry::graph, Function.identity()));
    }

    private Prepared prepare(String dataset, InternalData.Exported exported, Instant time, List<String> graphs, Content content, Exchange record, long others) {
        var context = exported.context();
        var bases = bases(dataset, content.bases());
        boolean isFromLog = content.isDifference() && bases.isEmpty() && (content.receiver() != null || content.exchange() != null);
        var cimXml = schemas.of(new RemoteState(store, dataset, context.commit()));
        // The last examination is the one of the models that the register contains afterwards.
        var checked = new AtomicReference<List<File>>();
        // Find a problem before the register changes and before the client gets the first model.
        exporter.export(dataset, context, cimXml.schemas(), times(dataset, context.commit(), time), graphs == null ? null : new HashSet<>(graphs), Differences.NONE, models -> {
            var starts = isFromLog ? received(dataset, content, models.stream().map(model -> model.entry().graph()).toList()) : bases;
            checked.set(check(dataset, context, models.stream().map(model -> {
                var previous = !content.isDifference() ? null : bases.isEmpty() && !isFromLog ? exporter.previous(dataset, model.entry()) : starts.get(model.entry().graph());
                return new File(model, previous, previous == null ? null : previous.revision());
            }).toList()));
        });
        // The receiver has a model that is its own start.
        var files = checked.get().stream().filter(file -> !isKnown(file)).toList();
        if (files.isEmpty()) {
            record.result = ExchangeLog.Result.NO_CHANGE;
        }
        files.forEach(file -> record.models.add(file.model().entry().model()));
        return new Prepared(dataset, context, cimXml, files, others, exported.leftOut());
    }

    /** In a study, the scenario time of the request only selects data. The period tells when data without a time is valid. */
    // [impl->dsn~study-export~5]
    private Exporter.Times times(String dataset, UUID commit, Instant wanted) {
        if (types.hasNoTimes(dataset)) {
            return new Exporter.Times(wanted, null);
        }
        var origin = store.graphOrEmpty(dataset, commit, Study.GRAPH);
        return new Exporter.Times(null, origin.isEmpty() ? null : Study.of(dataset, origin).start());
    }

    private static boolean isKnown(File file) {
        return file.previous() != null && file.previous().model().equals(file.model().entry().model());
    }

    /**
     * Make sure that CIMXML can contain all models.
     *
     * @return the same files. A difference model cannot contain each change, for example of a blank node. Then the file becomes a full model.
     */
    // [impl->dsn~parallel-export~1]
    // [impl->dsn~difference-model-export~7]
    private List<File> check(String dataset, Context context, List<File> files) {
        var sizes = new Sizes(store.graphs(dataset, context.commit()));
        var checked = new ArrayList<File>();
        try (var tasks = new OrderedTasks<File>(file -> 0, checked::add)) {
            for (var file : files) {
                boolean isDifference = file.previous() != null && !isKnown(file);
                tasks.add(sizes.of(file.model()) * (isDifference ? BYTES_FOR_DIFFERENCE : BYTES_FOR_CHECK), () -> fetch(dataset, context, isDifference ? file : new File(file.model(), null, null)), (data, stop) -> {
                    var content = data.content().get();
                    CimXml.checkFull(file.model().entry().headerGraph(), content);
                    if (!isDifference) {
                        return file;
                    }
                    var from = data.previous().get();
                    return CimXml.canWriteDifference(from, file.model().entry().headerGraph(), content) ? file : new File(file.model(), null, null);
                });
            }
            tasks.finish();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return checked;
    }

    /** The number of statements in the graphs of a commit. */
    private record Sizes(Map<Node, Long> graphs) {

        /** The list does not contain a graph that exists only in an older commit. Then the largest graph is the estimate. */
        long of(Exporter.Exported model) {
            var size = graphs.get(model.item().data().part().model());
            return size != null ? size : graphs.values().stream().mapToLong(Long::longValue).max().orElse(0);
        }
    }

    /** Write the files into a ZIP archive. Several threads make the files, and the archive has the sequence of the list. */
    // [impl->dsn~parallel-export~1]
    public void writeArchive(Prepared prepared, OutputStream out) throws IOException {
        var sizes = new Sizes(store.graphs(prepared.dataset(), prepared.context().commit()));
        // After an error, nobody closes this stream. Thus the directory at the end is missing, and the client sees that the archive is not complete.
        var zip = new ZipArchiveOutputStream(out);
        try (var tasks = new OrderedTasks<ZipPart>(ZipPart::bytes, part -> part.writeTo(zip))) {
            for (var file : prepared.files()) {
                tasks.add(sizes.of(file.model()) * (file.previous() == null ? BYTES_FOR_FULL : BYTES_FOR_DIFFERENCE),
                        () -> fetch(prepared.dataset(), prepared.context(), file), (data, stop) -> new ZipPart(file.name(), stop, content -> write(prepared, file, data, content)));
            }
            tasks.finish();
        }
        zip.finish();
    }

    /** The content of a file and of its previous model, as {@link StoreClient#fetch} gives them. The previous content is null for a full model. */
    private record Data(Supplier<Graph> content, Supplier<Graph> previous) {
    }

    private Data fetch(String dataset, Context context, File file) {
        return new Data(fetch(dataset, context, file.model()),
                file.previous() == null ? null : store.fetch(dataset, file.source(), NodeFactory.createURI(file.previous().graph())));
    }

    private Supplier<Graph> fetch(String dataset, Context context, Exporter.Exported model) {
        return store.fetch(dataset, model.item().source(context.commit()), model.item().data().part().model());
    }

    public void write(Prepared prepared, File file, OutputStream out) {
        write(prepared, file, fetch(prepared.dataset(), prepared.context(), file), out);
    }

    private static void write(Prepared prepared, File file, Data data, OutputStream out) {
        var cimXml = prepared.cimXml();
        var content = data.content().get();
        var previous = file.previous();
        if (previous == null) {
            cimXml.writeFull(file.model().entry().headerGraph(), content, out);
        } else {
            var from = data.previous().get();
            if (file.model().before() != null && (hasBlankNode(from) || hasBlankNode(content) || !CimXml.canWriteDifference(from, file.model().entry().headerGraph(), content))) {
                // A difference model cannot contain each statement, for example no blank node.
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
