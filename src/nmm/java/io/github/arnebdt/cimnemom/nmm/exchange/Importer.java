package io.github.arnebdt.cimnemom.nmm.exchange;

import de.soptim.opencgmes.cimxml.graph.CimHeaderForm;
import de.soptim.opencgmes.cimxml.sparql.core.CimDatasetGraph;
import io.github.arnebdt.cimnemom.nmm.model.CimXml.Model;
import io.github.arnebdt.cimnemom.nmm.model.CimXml;
import io.github.arnebdt.cimnemom.nmm.model.ModelHeaders;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData.Link;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.register.Dependencies;
import io.github.arnebdt.cimnemom.nmm.register.ExchangeLog;
import io.github.arnebdt.cimnemom.nmm.register.Register;
import io.github.arnebdt.cimnemom.text.RequestTexts;
import io.github.arnebdt.cimnemom.text.WorkTime;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.GraphSeries;
import io.github.arnebdt.cimnemom.version.GraphTasks;
import io.github.arnebdt.cimnemom.version.State;
import io.github.arnebdt.cimnemom.version.Uuid7;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.web.Access;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;

/**
 * Calculates the commits of one import.
 *
 * <p>The newest version of each model goes to the branch. Older versions go to commits beside the branch. Thus the register can
 * refer to each version, and the branch gets a maximum of one commit.
 */
// [impl->dsn~model-import~5]
public final class Importer {

    /** Reads from the dataset. */
    public interface Reader {
        /** Read a graph of any commit. The result is empty if the commit does not contain it. */
        Graph read(UUID commit, Node graph);

        /** Find exchanged models with their identifiers. */
        Map<String, Register.Entry> models(Collection<String> ids);

        /** All exchanged models of some working data. */
        List<Register.Entry> exchanged(Node graph);

        /** The information about the working data of any commit. */
        Map<Node, WorkingData> data(UUID commit);

        /** Test if the history of the branch contains a commit. */
        boolean contains(UUID commit);

        /** Test if the history of a commit contains an older one. */
        boolean contains(UUID commit, UUID older);

        /** The commits of the branch that changed a graph, from new to old. Merged commits are not in the list, but their merges are. */
        List<Commit> changesOf(Node graph, UUID since);

        /** All exchanged models of more than one graph. For each graph, they are from new to old. */
        default List<Register.Entry> exchanged(Collection<Node> graphs) {
            return graphs.stream().flatMap(graph -> exchanged(graph).stream()).toList();
        }

        /** Read many graphs of the branch at the same time, if this is quicker than one after the other. */
        default void prepare(Collection<Node> graphs) {
        }

        /** What the user can do in the branch. */
        default Access access() {
            return Access.ALL;
        }
    }

    /**
     * One new commit.
     *
     * @param changes the changes relative to the newest commit of the branch
     */
    public record Step(UUID commit, Changes changes) {
    }

    /**
     * The result of the calculation.
     *
     * @param beside  the commits beside the branch
     * @param main    the commit on the branch. Its changes can be empty.
     * @param entries the new entries of the register
     * @param data    the working data that the client sent, for a validation
     * @param sent    all models in the request, also without a change
     * @param notNewest the models that are not the newest version of master data. It is empty for all other datasets.
     */
    public record Plan(List<Step> beside, Step main, List<Register.Entry> entries, Set<Node> data, List<Model> sent, List<Model> notNewest) {

        /** The names of the graphs of all models in the request. */
        List<String> names() {
            return sent.stream().map(model -> model.part().model().getURI()).distinct().toList();
        }
    }

    /** A model of the request. The entry is null if the server does not know it. Then the plan selects a commit. */
    private static final class Candidate {
        private final Model model;
        private final Part part;
        private final Register.Entry entry;
        private UUID commit;

        private Candidate(Model model, Register.Entry entry) {
            this.model = model;
            this.entry = entry;
            this.part = entry == null ? model.part() : Part.of(NodeFactory.createURI(entry.graph())).orElseThrow();
        }

        private boolean isNew() {
            return entry == null;
        }

        /** The header refers to working data, and not to exchanged models. Then only an export makes an exchanged model from it. */
        private boolean isWorkingData() {
            return isNew() && model.values(model.form().dependency()).stream().anyMatch(Importer::isWorkingData);
        }
    }

    private final State state;
    private final Map<Node, WorkingData> newest;
    private final CimXml cimXml;
    private final Reader reader;
    private final Part.Target target;
    private final Instant now;
    private final Dependencies register;
    /** All models of the request, by their identifiers. */
    private final Map<String, Model> models = new LinkedHashMap<>();
    private final Map<String, Candidate> candidates = new LinkedHashMap<>();
    private List<CimDatasetGraph> documents = List.of();
    /** The limits for the work. The threads count their time separately. */
    private RequestTexts texts;
    /** The model that each difference model of the request changes. */
    private final Map<String, String> bases = new HashMap<>();
    /** The models that the user selected as the newest version. */
    private final Set<String> selected;
    /** The exchanged models of the changed graphs in master data, by the names of the graphs. */
    private final Map<String, List<Register.Entry>> exchanged = new HashMap<>();
    private final List<Model> notNewest = new ArrayList<>();
    /** The difference models whose base is other working data, for example the data of an earlier hour. */
    private final Set<String> fromOtherData = new HashSet<>();
    /** The contents of models from the server. */
    private final Map<String, Graph> contents = new HashMap<>();

    /**
     * @param state  the newest commit of the branch
     * @param newest the information about the working data of this commit
     */
    public Importer(State state, Map<Node, WorkingData> newest, CimXml cimXml, Reader reader, Part.Target target, Instant now) {
        this(state, newest, cimXml, reader, target, now, Set.of());
    }

    /** @param selected the identifiers of the models that the user selected as the newest version. This is possible only in master data. */
    Importer(State state, Map<Node, WorkingData> newest, CimXml cimXml, Reader reader, Part.Target target, Instant now, Set<String> selected) {
        this.selected = selected;
        this.state = state;
        this.newest = newest;
        this.cimXml = cimXml;
        this.reader = reader;
        this.target = target;
        this.now = now;
        this.register = new Dependencies(reader::models, profile -> false);
    }

    /** Test if a dependency is the name of working data, for example cgmes:model:SSH:north:20260101T000000Z#COMMIT. */
    private static boolean isWorkingData(String dependency) {
        return Part.of(NodeFactory.createURI(dependency.split("#", 2)[0])).isPresent();
    }

    /** A calculation made the model for exactly this content. */
    // [impl->dsn~working-data-links~1]
    private Link workingDataLink(String dependency) {
        var link = Link.of(NodeFactory.createURI(dependency));
        // For hidden data, the answer is the same as for unknown data.
        if (link.revision() == null || !reader.access().canRead(link.graph().getURI()) || !newest.containsKey(link.graph())
                || !link.revision().equals(newest.get(link.graph()).revision()) && !reader.contains(link.revision())) {
            throw new VersionException(Code.MODEL_CONFLICT, "The branch does not contain the working data " + dependency + ". Read the context again and repeat the calculation.");
        }
        return link;
    }

    /** The identifiers in the headers. One request to the register is quicker than many. */
    static Set<String> identifiers(List<CimDatasetGraph> documents) {
        var ids = new LinkedHashSet<String>();
        for (var document : documents) {
            ids.add(CimXml.model(document).toString());
            ids.addAll(CimXml.supersedes(document));
            document.getModelHeader().find(document.getModelHeader().getModel(), Node.ANY, Node.ANY)
                    .filterKeep(t -> Stream.of(CimHeaderForm.values()).anyMatch(form -> form.dependency().equals(t.getPredicate())))
                    .forEach(t -> ids.add(CimXml.correctIri(t.getObject()).toString()));
        }
        return ids;
    }

    public Plan plan(List<CimDatasetGraph> documents) {
        try (var request = new RequestTexts("An import")) {
            return plan(new FileReading.Received(documents, Collections.nCopies(documents.size(), null), documents.size(), request));
        }
    }

    /** @throws VersionException with the problems of all files, if there are some */
    Plan plan(FileReading.Received received) {
        this.documents = received.models();
        this.texts = received.texts();
        // One request finds all models. With one request for each model of the branch, an import would become slower as the dataset grows.
        var unchanged = newest.values().stream().filter(data -> !data.isChanged()).toList();
        // In master data, the time of the last imported model is important, and after a change only the register contains it.
        // [impl->dsn~master-data-sequence~1]
        var last = target.hasNoTimes() ? newest.values().stream().filter(data -> data.imported() != null).toList() : unchanged;
        register.models(Stream.concat(identifiers(documents).stream(), last.stream().map(WorkingData::imported)).toList());
        // The commit contains the received header. It is sufficient if the register does not have the entry.
        for (var data : unchanged) {
            register.addIfUnknown(data.imported(), () -> Register.Entry.of(NodeFactory.createURI(data.imported()), data.part(), data.revision(), now, ExchangeLog.Type.IMPORT,
                    data.receivedHeader().orElseThrow()));
        }
        var problems = new FileProblems();
        readAll(problems);
        var changes = new Changes();
        for (int i = 0; i < documents.size(); i++) {
            var model = models.get(CimXml.model(documents.get(i)).toString());
            if (model != null && !candidates.containsKey(model.model().toString())) {
                var entry = register.model(model.model().toString());
                problems.attempt(i, () -> {
                    if (entry != null) {
                        requireSame(model, entry);
                        requireNoTime(entry);
                    }
                });
                candidates.put(model.model().toString(), new Candidate(model, entry));
            }
        }
        // A file in the format Jelly can contain many models.
        problems.check(documents.size(), documents.size() == received.files() ? "file" : "model", names(received));
        requireOneSelection();
        var main = Uuid7.create(now);
        var beside = assignCommits(main, changes);
        var steps = new ArrayList<Step>();
        beside.forEach(commit -> steps.add(new Step(commit, new Changes())));
        create(main, changes);
        var calculations = new ArrayList<Calculation>();
        steps.forEach(step -> add(step.commit(), step.changes(), calculations));
        add(main, changes, calculations);
        replace(calculations);
        var entries = candidates.values().stream().filter(item -> item.isNew() && !item.isWorkingData()).map(item -> Register.Entry.of(item.model.model(), item.model.part(), item.commit, now,
                ExchangeLog.Type.IMPORT, item.model.header())).toList();
        return new Plan(steps, new Step(main, changes), entries, dataWithLinks(changes),
                candidates.values().stream().map(item -> item.model).toList(), notNewest);
    }

    // Read

    private static FileProblems.Names names(FileReading.Received received) {
        return new FileProblems.Names() {
            @Override
            public String file(int position) {
                return received.names().get(position);
            }

            @Override
            public String model(int position) {
                return CimXml.model(received.models().get(position)).toString();
            }
        };
    }

    /** What the service reads before it makes a model. The base is null for a full model. */
    private record Input(Model base, Part.Target target) {
    }

    /** Make the full models, and then the difference models from the links in their headers. */
    // [impl->dsn~import-links~1]
    private void readAll(FileProblems problems) {
        var links = new ModelLinks(documents.stream().map(CimXml.Header::of).toList(), id -> readable(id).isPresent());
        links.report(problems);
        for (var level : links.levels()) {
            var inputs = new HashMap<Integer, Input>();
            for (int i : level) {
                var base = links.base(i);
                links.skip(i, problems);
                problems.attempt(i, () -> inputs.put(i, base == null ? new Input(null, targetOf(documents.get(i))) : new Input(base(base), target)));
            }
            // The models of one level do not need each other. The register and the store are not for many threads, thus the threads do not use them.
            var made = new ConcurrentHashMap<Integer, Model>();
            GraphTasks.forEach(inputs.keySet(), i -> problems.attempt(i, () -> {
                var input = inputs.get(i);
                var work = new WorkTime(texts);
                made.put(i, input.base() == null ? cimXml.full(documents.get(i), input.target(), work) : cimXml.difference(documents.get(i), input.base(), input.target(), work));
            }));
            for (int i : level) {
                problems.attempt(i, () -> {
                    var base = inputs.get(i).base();
                    var model = made.get(i);
                    add(model);
                    if (base != null) {
                        bases.put(model.model().toString(), base.model().toString());
                        if (!base.part().equals(model.part())) {
                            fromOtherData.add(model.model().toString());
                        }
                    }
                });
            }
        }
    }

    /**
     * The header md:FullModel does not tell that a model is a boundary or common data. If the server knows the model or its previous version,
     * the new version has the same purpose.
     */
    // [impl->dsn~shared-data~1]
    private Part.Target targetOf(CimDatasetGraph document) {
        if (target.kind() != null) {
            return target;
        }
        return Stream.concat(Stream.of(CimXml.model(document).toString()), CimXml.supersedes(document).stream()).map(register::model)
                .filter(entry -> entry != null && reader.access().canRead(entry.graph())).findFirst()
                .flatMap(entry -> Part.of(NodeFactory.createURI(entry.graph()))).filter(part -> part.kind() != Part.Kind.GRID)
                .map(part -> target.with(part.kind())).orElse(target);
    }

    private void add(Model model) {
        // This comes before each comparison. Thus the answer does not tell if the server has the same content.
        if (reader.access().operations(model.part().model().getURI()).size() < 2) {
            throw Access.denied(model.part().model());
        }
        var other = models.putIfAbsent(model.model().toString(), model);
        if (other != null && !isEqual(other, model.header(), model.content())) {
            throw differentContent(model.model());
        }
    }

    // [impl->dsn~file-limits~2]
    private boolean isEqual(Model model, Graph header, Graph content) {
        var work = new WorkTime(texts);
        return CimXml.isEqualHeader(model.header(), header, work) && CimXml.isEqual(model.content(), content, work);
    }

    private static VersionException differentContent(Node model) {
        return new VersionException(Code.MODEL_CONFLICT, "The model " + model + " exists with different content. A new version of a model must have a new IRI.");
    }

    /** The result contains the content of the model. For hidden data, the answer is the same as for an unknown model. */
    private Optional<Register.Entry> readable(String id) {
        return Optional.ofNullable(register.model(id)).filter(entry -> reader.access().canRead(entry.graph()));
    }

    /** Get the model that a difference model changes. */
    private Model base(ModelLinks.Base base) {
        if (base.position() >= 0) {
            return models.get(base.model());
        }
        var entry = readable(base.model()).orElseThrow();
        var header = entry.headerGraph();
        return new Model(Part.of(NodeFactory.createURI(entry.graph())).orElseThrow(), entry.node(), CimHeaderForm.of(header, entry.node()).orElseThrow(), header, content(entry));
    }

    /** Many files can start from the same model. The service reads it one time. */
    private Graph content(Register.Entry entry) {
        return contents.computeIfAbsent(entry.model(), id -> read(entry));
    }

    private Graph read(Register.Entry entry) {
        var graph = NodeFactory.createURI(entry.graph());
        var current = newest.get(graph);
        return current != null && current.revision().equals(entry.revision()) ? state.graph(graph) : reader.read(entry.revision(), graph);
    }

    private VersionException combinable(String text, UUID start) {
        return VersionException.combinable(start == null && documents.size() > 1 ? text + " You can also send each file separately." : text, start);
    }

    /**
     * The commit at which a client can import the complete request. All its difference models must change the data of this commit. Otherwise a part of
     * the request would have no effect.
     *
     * @return null if the branch has no such commit, or if the request contains a full model. A full model replaces data and does not contain changes.
     */
    private UUID start() {
        var sent = documents.stream().map(document -> CimXml.model(document).toString()).collect(Collectors.toSet());
        var entries = new ArrayList<Register.Entry>();
        for (var document : documents) {
            var ids = CimXml.supersedes(document);
            var entry = ids.stream().map(register::model).filter(Objects::nonNull).findFirst();
            if (!document.isDifferenceModel()) {
                return null;
            }
            if (ids.stream().noneMatch(sent::contains)) {
                if (entry.isEmpty()) {
                    return null;
                }
                entries.add(entry.get());
            }
        }
        // The identifiers of the commits contain their time. An earlier commit does not contain the last model.
        return entries.stream().map(Register.Entry::revision).max(Comparator.comparing(UUID::toString)).filter(reader::contains).filter(commit -> {
            var data = reader.data(commit);
            return entries.stream().map(entry -> Optional.ofNullable(data.get(NodeFactory.createURI(entry.graph()))).filter(item -> item.revision().equals(entry.revision())))
                    .allMatch(Optional::isPresent);
        }).orElse(null);
    }

    // Known models

    // [impl->dsn~model-register~3]
    private void requireSame(Model model, Register.Entry entry) {
        if (!reader.access().canRead(entry.graph()) || !isEqual(model, entry.headerGraph(), content(entry))) {
            throw differentContent(model.model());
        }
    }

    /** Before a user gave the type to the dataset, its models had times. Their data stays in the old commits, and nobody can bring it back. */
    // [impl->dsn~master-data-names~1]
    private void requireNoTime(Register.Entry entry) {
        if (target.hasNoTimes() && !Part.of(NodeFactory.createURI(entry.graph())).orElseThrow().time().isEmpty()) {
            throw new VersionException(Code.MODEL_CONFLICT, "The server knows the model " + entry.model() + " from a time when this dataset was not master data. "
                    + "Send the data with a new identifier, or use a new dataset.");
        }
    }

    /** The server knows the model, but this branch does not contain it. */
    private void restore(Register.Entry entry, Changes changes) {
        var graph = NodeFactory.createURI(entry.graph());
        var info = Part.of(graph).orElseThrow().info();
        changes.graphs().putAll(Changes.replace(state, graph, reader.read(entry.revision(), graph)).graphs());
        changes.graphs().putAll(Changes.replace(state, info, reader.read(entry.revision(), info)).graphs());
    }

    /** Test if a model must replace the data on the branch. If the branch contained a known model before, its data is newer. */
    private boolean replaces(Candidate candidate, WorkingData current) {
        if (current == null || candidate.isWorkingData()) {
            return true;
        }
        if (!candidate.isNew() && (current.revision().equals(candidate.entry.revision())
                || candidate.entry.model().equals(current.imported()) || reader.contains(candidate.entry.revision()))) {
            return false;
        }
        return target.hasNoTimes() ? isNewerThanLast(candidate.model, current) : isNewer(candidate.model, current);
    }

    // The sequence in master data

    /**
     * What the sequence of the versions needs from a model.
     *
     * @param time    the scenario time or the start of the period, or null
     * @param version the version, or null
     */
    private record Exchanged(String id, Instant time, String version) {
        private static Exchanged of(Model model) {
            return new Exchanged(model.model().toString(), model.time(), model.version());
        }
    }

    // [impl->dsn~master-data-sequence~1]
    private boolean isNewerThanLast(Model model, WorkingData current) {
        var last = lastExchanged(current);
        if (last == null) {
            return true;
        }
        var sent = Exchanged.of(model);
        boolean isAfter = supersedes(sent.id(), last.id());
        if (isAfter != supersedes(last.id(), sent.id())) {
            return isAfter;
        }
        return compare(sent, last) >= 0;
    }

    /** Compare two models without a link between them. The result is 0 if the times and the versions give no answer. */
    // [impl->dsn~master-data-sequence~1]
    private static int compare(Exchanged one, Exchanged other) {
        int times = one.time() == null || other.time() == null ? 0 : one.time().compareTo(other.time());
        return times != 0 ? times : ModelHeaders.compareVersions(one.version(), other.version());
    }

    /** The last imported model of the branch, or a newer model that this server exported from the branch. It is null if nobody exchanged the data. */
    // [impl->dsn~master-data-sequence~1]
    private Exchanged lastExchanged(WorkingData current) {
        var imported = current.imported() == null ? null : register.model(current.imported());
        // The identifiers of the commits contain their time. If a commit has more than one export, the first one tells how the content was new.
        var exports = exchanged.getOrDefault(current.part().model().getURI(), List.of()).reversed().stream()
                .filter(entry -> entry.type() == ExchangeLog.Type.EXPORT && (imported == null || entry.revision().toString().compareTo(imported.revision().toString()) >= 0))
                .sorted(Comparator.comparing((Register.Entry entry) -> entry.revision().toString()).reversed()).toList();
        for (var entry : exports) {
            if (entry.revision().equals(current.revision()) || reader.contains(entry.revision())) {
                return exchanged(entry);
            }
        }
        return imported != null ? exchanged(imported) : current.imported() == null ? null : new Exchanged(current.imported(), null, current.importedVersion());
    }

    private static Exchanged exchanged(Register.Entry entry) {
        return new Exchanged(entry.model(), entry.scenarioTime(), entry.version());
    }

    /** Test if a model replaces a different one, directly or through known models. */
    private boolean supersedes(String id, String other) {
        var done = new HashSet<>(Set.of(id));
        var next = new ArrayDeque<>(directlyBefore(id));
        var work = new WorkTime(texts);
        while (!next.isEmpty()) {
            work.step();
            var version = next.pop();
            if (version.equals(other)) {
                return true;
            }
            if (done.add(version)) {
                next.addAll(directlyBefore(version));
            }
        }
        return false;
    }

    /** Read the exchanged models of all graphs with one request. A long history then needs no request for each version. */
    // [impl->dsn~master-data-sequence~1]
    private void readExchanged(Map<Part, List<Candidate>> groups) {
        var graphs = groups.entrySet().stream().filter(item -> item.getValue().size() > 1 || newest.containsKey(item.getKey().model())).map(item -> item.getKey().model()).toList();
        if (graphs.isEmpty()) {
            return;
        }
        var entries = reader.exchanged(graphs);
        register.add(entries);
        entries.forEach(entry -> exchanged.computeIfAbsent(entry.graph(), graph -> new ArrayList<>()).add(entry));
    }

    // [impl->dsn~master-data-sequence~1]
    private void requireOneSelection() {
        var graphs = new HashMap<Part, String>();
        for (var id : selected) {
            var candidate = candidates.get(id);
            if (candidate == null) {
                throw new VersionException(Code.INVALID, "The request does not contain the model of the parameter newest: " + id);
            }
            var other = graphs.putIfAbsent(candidate.part, id);
            if (other != null) {
                throw new VersionException(Code.INVALID, "Only one model of the same data can be the newest one, and not the two models " + other + " and " + id + ".");
            }
        }
    }

    private boolean isSelected(Candidate candidate) {
        return selected.contains(candidate.model.model().toString());
    }

    // New models

    private boolean isNewer(Model model, WorkingData current) {
        var previous = model.values(model.form().previous());
        var exported = reader.exchanged(current.part().model()).stream().filter(entry -> entry.type() == ExchangeLog.Type.EXPORT
                && ModelHeaders.compareVersions(model.version(), entry.version()) < 0 && !previous.contains(entry.model())).toList();
        // This server exported a newer version. It is important only if it comes from this branch.
        if (exported.stream().anyMatch(entry -> reader.contains(entry.revision()))) {
            return false;
        }
        if (current.imported() == null || previous.contains(current.imported())) {
            return true;
        }
        var header = current.receivedHeader();
        if (header.isPresent() && WorkingData.values(header.get(), NodeFactory.createURI(current.imported()), current.form().previous())
                .contains(model.model().toString())) {
            return false;
        }
        return ModelHeaders.compareVersions(model.version(), current.importedVersion()) >= 0;
    }

    /** Compare two models without a link between them. If all values are equal, the first one is newer. */
    private boolean isNewer(Model model, Model other) {
        int versions = target.hasNoTimes() ? compare(Exchanged.of(model), Exchanged.of(other)) : ModelHeaders.compareVersions(model.version(), other.version());
        return versions != 0 ? versions > 0 : Objects.toString(created(model), "").compareTo(Objects.toString(created(other), "")) >= 0;
    }

    private static String created(Model model) {
        return WorkingData.value(model.header(), model.model(), model.form().created());
    }

    /** Sort the versions of the same working data from old to new. The links are more important than the versions and the times in the headers. */
    // [impl->dsn~model-import~5]
    private List<Candidate> sort(List<Candidate> group) {
        if (group.size() < 2) {
            return group;
        }
        var inGroup = group.stream().collect(Collectors.toMap(candidate -> candidate.model.model().toString(), candidate -> candidate));
        var before = new HashMap<Candidate, Set<Candidate>>();
        group.forEach(candidate -> before.put(candidate, directlyBefore(candidate, inGroup)));
        var waiting = new LinkedHashSet<>(group);
        var sorted = new ArrayList<Candidate>();
        var work = new WorkTime(texts);
        while (!waiting.isEmpty()) {
            Candidate oldest = null;
            boolean isFree = false;
            for (var candidate : waiting) {
                work.step();
                boolean hasNoneBefore = Collections.disjoint(before.get(candidate), waiting);
                // Full models can supersede each other in a circle. Then no model is free, and the links have no effect.
                if (oldest == null || hasNoneBefore && !isFree || hasNoneBefore == isFree && !isNewer(candidate.model, oldest.model)) {
                    oldest = candidate;
                    isFree = hasNoneBefore;
                }
            }
            waiting.remove(oldest);
            sorted.add(oldest);
        }
        return sorted;
    }

    /** The nearest models of the group that a model supersedes, directly or through models that are not in the group. */
    private Set<Candidate> directlyBefore(Candidate candidate, Map<String, Candidate> group) {
        var found = new HashSet<Candidate>();
        var done = new HashSet<String>();
        var work = new WorkTime(texts);
        var next = new ArrayDeque<>(candidate.model.values(candidate.model.form().previous()));
        while (!next.isEmpty()) {
            work.step();
            var id = next.pop();
            if (!done.add(id)) {
                continue;
            }
            var other = group.get(id);
            var model = models.get(id);
            if (other != null) {
                if (other != candidate) {
                    found.add(other);
                }
            } else if (model != null) {
                next.addAll(model.values(model.form().previous()));
            } else {
                // In the register, a chain through other times can be very long. It does not come back to this time.
                Optional.ofNullable(register.model(id)).filter(entry -> entry.graph().equals(candidate.part.model().getURI()))
                        .ifPresent(entry -> next.addAll(entry.values(CimHeaderForm::previous)));
            }
        }
        return found;
    }

    /**
     * Select the commit for each new model, and restore known models that the branch does not contain.
     *
     * @return the commits beside the branch
     */
    private List<UUID> assignCommits(UUID main, Changes changes) {
        var groups = new LinkedHashMap<Part, List<Candidate>>();
        for (var candidate : candidates.values()) {
            groups.computeIfAbsent(candidate.part, part -> new ArrayList<>()).add(candidate);
        }
        if (target.hasNoTimes()) {
            readExchanged(groups);
        }
        groups.replaceAll((part, group) -> {
            var sorted = new ArrayList<>(sort(group));
            // The decision of the user is more important than all others.
            sorted.sort(Comparator.comparing(this::isSelected));
            return sorted;
        });
        var beside = new ArrayList<UUID>();
        groups.forEach((part, group) -> {
            var current = newest.get(part.model());
            requireSameAuthority(part, group, current);
            var last = group.getLast();
            boolean isSelected = isSelected(last);
            boolean isNewest = isSelected ? !isPresent(last, current) : replaces(last, current);
            if (isNewest && !isSelected) {
                requireNothingLost(last, group, current);
            }
            if (target.hasNoTimes()) {
                group.stream().filter(candidate -> isNewest ? candidate != last : !isPresent(candidate, current)).forEach(candidate -> notNewest.add(candidate.model));
            }
            int position = 0;
            for (var candidate : group) {
                if (candidate == last && isNewest) {
                    if (candidate.isNew()) {
                        candidate.commit = main;
                    } else {
                        restore(candidate.entry, changes);
                    }
                } else if (candidate.isNew()) {
                    if (position == beside.size()) {
                        beside.add(Uuid7.create(now));
                    }
                    candidate.commit = beside.get(position++);
                }
            }
        });
        return beside;
    }

    /** The branch contains exactly the content of a known model. */
    private static boolean isPresent(Candidate candidate, WorkingData current) {
        return !candidate.isNew() && current != null && candidate.entry.revision().equals(current.revision());
    }

    /** Two difference models can change the same model. Each one contains only its own changes, and the changes of the other one would disappear. */
    // [impl->dsn~difference-model-import~10]
    private void requireNothingLost(Candidate last, List<Candidate> group, WorkingData current) {
        var id = last.model.model().toString();
        if (!bases.containsKey(id)) {
            return;
        }
        var present = current == null ? Set.<String>of() : importedInto(current, id);
        var others = Stream.concat(group.stream().map(other -> other.model.model().toString()).filter(bases::containsKey), present.stream()).distinct()
                .filter(other -> !other.equals(id) && !other.equals(bases.get(id))).toList();
        // Usually, a difference model changes the present version. Then the service does not read the history.
        if (others.isEmpty()) {
            return;
        }
        var before = previousVersions(id);
        // After a difference from other data, a higher version replaces the content, as a full model does.
        others.stream().filter(other -> !fromOtherData.contains(id) || ModelHeaders.compareVersions(last.model.version(), versionOf(other)) <= 0)
                .filter(other -> !before.contains(other))
                .filter(other -> !Collections.disjoint(previousVersions(other), before)).findFirst().ifPresent(other -> {
                    throw combinable("The difference model " + id + " changes the model " + bases.get(id) + ". The model " + other
                            + " also comes from an earlier version, and its changes would disappear. If the sender knows this model, ask for the differences from it. Otherwise make a branch at the commit of the earlier version, import the difference model there, and merge the branches."
                            + (target.hasNoTimes() ? " If the other changes can disappear, select the model with the parameter newest." : ""),
                            present.contains(other) ? start() : null);
                });
    }

    /** The nearest model before a difference model that the server knows. The models between them are in the request. It can be null. */
    private Register.Entry newestKnownBase(String id) {
        var base = bases.get(id);
        while (base != null && register.model(base) == null) {
            base = bases.get(base);
        }
        return base == null ? null : register.model(base);
    }

    /**
     * The imported models in the working data: the last one, and the models from other sources that somebody merged with it. An import replaces the changes
     * of users, but not the changes of a different source.
     *
     * @param id the new difference model
     */
    private Set<String> importedInto(WorkingData current, String id) {
        var result = new LinkedHashSet<String>();
        if (current.imported() == null) {
            return result;
        }
        result.add(current.imported());
        var last = register.model(current.imported());
        // Without a change after the last import, there was no merge. This is the usual case.
        if (!current.isChanged() || last == null) {
            return result;
        }
        var graph = current.part().model();
        var exchanged = reader.exchanged(graph);
        // One request to the register is quicker than one for each version.
        register.models(exchanged.stream().map(Register.Entry::model).toList());
        var before = previousVersions(id);
        var candidates = exchanged.stream().filter(entry -> entry.type() == ExchangeLog.Type.IMPORT && !before.contains(entry.model())
                && !entry.model().equals(current.imported()) && reader.contains(entry.revision())).toList();
        var base = newestKnownBase(id);
        List<Commit> commits = null;
        for (var entry : candidates) {
            var revision = entry.revision();
            // The last import and the start of the new model contain it, or replaced it.
            if (reader.contains(last.revision(), revision) || base != null && reader.contains(base.revision(), revision)) {
                continue;
            }
            // Usually, the merged import is beside the last one. If it came after it, only the merge tells that nobody cancelled it.
            if (reader.contains(revision, last.revision())) {
                commits = commits != null ? commits : reader.changesOf(graph, last.revision());
                if (!isMerged(revision, commits)) {
                    continue;
                }
            }
            result.add(entry.model());
        }
        return result;
    }

    /** Test if a commit came into the branch with a merge that nobody cancelled. */
    private boolean isMerged(UUID revision, List<Commit> commits) {
        if (commits.stream().anyMatch(commit -> commit.id().equals(revision))) {
            return false;
        }
        // The list is from new to old, and the oldest commit with this import is the merge.
        return commits.stream().filter(commit -> commit.parents().size() > 1 && reader.contains(commit.id(), revision)).reduce((newer, older) -> older)
                .filter(merge -> commits.stream().noneMatch(commit -> merge.id().equals(commit.reverts()))).isPresent();
    }

    private String versionOf(String id) {
        var model = models.get(id);
        var entry = model == null ? register.model(id) : null;
        return model != null ? model.version() : entry == null ? null : entry.version();
    }

    /** The model and all models that it replaces, directly or through others. */
    private Set<String> previousVersions(String id) {
        var result = new LinkedHashSet<String>();
        var next = new ArrayDeque<>(List.of(id));
        var work = new WorkTime(texts);
        while (!next.isEmpty()) {
            work.step();
            var version = next.pop();
            if (result.add(version)) {
                next.addAll(directlyBefore(version));
            }
        }
        return result;
    }

    /** The models that a known model replaces directly. */
    private List<String> directlyBefore(String id) {
        var result = new ArrayList<String>();
        Optional.ofNullable(bases.get(id)).ifPresent(result::add);
        var model = models.get(id);
        var entry = model == null ? register.model(id) : null;
        if (model != null) {
            result.addAll(model.values(model.form().previous()));
        } else if (entry != null) {
            result.addAll(entry.values(CimHeaderForm::previous));
        }
        return result;
    }

    /** The name of a graph contains a short form of the authority. Two authorities could have the same short form. */
    private void requireSameAuthority(Part part, List<Candidate> group, WorkingData current) {
        var first = current != null && current.authority() != null ? current.authority() : authority(group.getFirst().model);
        for (var candidate : group) {
            var authority = authority(candidate.model);
            if (first != null && authority != null && !authority.equals(first)) {
                throw new VersionException(Code.MODEL_CONFLICT, "The graph " + part.model() + " contains the data of " + first
                        + ", and the model " + candidate.model.model() + " is from " + authority + ". The server cannot give the two authorities different names.");
            }
        }
    }

    private String authority(Model model) {
        var authority = WorkingData.value(model.header(), model.model(), model.form().identity());
        return authority == null || authority.isEmpty() ? target.authority() : authority;
    }

    /**
     * A program can name all data that it used. If a different link leads to some of this data, its commit is an exact dependency below the link.
     * Then an export has only the usual dependencies, for example an SV that depends on TP and SSH.
     */
    // [impl->dsn~working-data-links~1]
    private List<Link> moveIndirect(List<Link> links) {
        var below = links.stream().map(link -> newest.get(link.graph())).filter(Objects::nonNull).flatMap(data -> data.links().stream()).map(Link::graph)
                .collect(Collectors.toSet());
        candidates.values().stream().filter(other -> links.stream().anyMatch(link -> link.graph().equals(other.part.model())))
                .flatMap(other -> other.model.values(other.model.form().dependency()).stream()).filter(Importer::isWorkingData)
                .forEach(id -> below.add(workingDataLink(id).graph()));
        var indirect = links.stream().filter(link -> below.contains(link.graph())).toList();
        links.removeAll(indirect);
        return indirect;
    }

    /** The data that the branch does not contain gets the internal form: the last time of each group is complete. */
    // [impl->dsn~import-differences~1]
    private void create(UUID commit, Changes changes) {
        var groups = new HashMap<String, List<Model>>();
        for (var candidate : candidates.values()) {
            var model = candidate.model;
            // A graph without statements does not exist.
            if (candidate.isNew() && candidate.commit.equals(commit) && !state.contains(model.part().model()) && !model.content().isEmpty()) {
                groups.computeIfAbsent(model.part().series(), name -> new ArrayList<>()).add(model);
            }
        }
        var arranged = new ConcurrentHashMap<String, List<GraphSeries.Member>>();
        GraphTasks.forEach(groups.keySet(), series -> {
            var group = groups.get(series);
            // A time without a part of a second comes before the same time with such a part.
            group.sort(Comparator.comparing(model -> model.part().time().replace("Z", "")));
            arranged.put(series, GraphSeries.arrange(group.stream().map(Model::content).toList()));
        });
        arranged.forEach((series, members) -> {
            var group = groups.get(series);
            for (int i = 0; i < members.size(); i++) {
                var member = members.get(i);
                changes.create(group.get(i).part().model(), member.graph(),
                        new Changes.Created(member.isComplete() ? null : group.get(member.base()).part().model(), member.change()));
            }
        });
    }

    /** The new content of a graph for one commit. */
    private record Calculation(Changes changes, Node graph, Graph content) {
    }

    /** Compare the new content with the present one, for many graphs at the same time. The changes keep the sequence of the models. */
    // [impl->dsn~import-differences~1]
    private void replace(List<Calculation> calculations) {
        reader.prepare(calculations.stream().map(Calculation::graph).toList());
        var results = new ConcurrentHashMap<Integer, Changes>();
        GraphTasks.forEach(IntStream.range(0, calculations.size()).boxed().toList(), i -> results.put(i, Changes.replace(state, calculations.get(i).graph(), calculations.get(i).content())));
        for (int i = 0; i < calculations.size(); i++) {
            calculations.get(i).changes().graphs().putAll(results.get(i).graphs());
        }
    }

    private void add(UUID commit, Changes changes, List<Calculation> calculations) {
        var created = changes.newGraphs();
        for (var candidate : candidates.values()) {
            if (candidate.isNew() && candidate.commit.equals(commit)) {
                var model = candidate.model;
                var links = new ArrayList<Link>();
                var exported = new ArrayList<Register.Entry>();
                var missing = new ArrayList<String>();
                for (var id : model.values(model.form().dependency())) {
                    if (isWorkingData(id)) {
                        links.add(workingDataLink(id));
                        continue;
                    }
                    var other = candidates.get(id);
                    var entry = register.model(id);
                    if (other != null && other.isNew()) {
                        links.add(new Link(other.part.model(), other.commit));
                    } else if (entry != null) {
                        links.add(Dependencies.link(entry));
                        exported.add(entry);
                    } else {
                        missing.add(id);
                    }
                }
                List<Link> indirect = register.exact(exported).entrySet().stream().map(item -> new Link(item.getKey(), item.getValue())).toList();
                if (candidate.isWorkingData()) {
                    indirect = new ArrayList<>(indirect);
                    indirect.addAll(moveIndirect(links));
                }
                if (!created.contains(model.part().model())) {
                    calculations.add(new Calculation(changes, model.part().model(), model.content()));
                }
                calculations.add(new Calculation(changes, model.part().info(),
                        WorkingData.create(model.part(), model.header(), model.model(), !candidate.isWorkingData(), target, commit, links, indirect, missing)));
            }
        }
    }

    // Validation

    /** The new working data and all data that it uses. */
    private Set<Node> dataWithLinks(Changes changes) {
        var result = new HashSet<Node>();
        var next = new ArrayDeque<Node>();
        models.values().forEach(model -> next.add(model.part().model()));
        while (!next.isEmpty()) {
            var graph = next.pop();
            var part = Part.of(graph).orElseThrow();
            boolean exists = newest.containsKey(graph) || changes.graphs().containsKey(part.info());
            if (exists && result.add(graph)) {
                next.addAll(links(part, changes));
            }
        }
        return result;
    }

    private Collection<Node> links(Part part, Changes changes) {
        var change = changes.graphs().get(part.info());
        var links = change == null || change.isEmpty() ? newest.containsKey(part.model()) ? newest.get(part.model()).links() : List.<Link>of()
                : change.additions().stream().filter(t -> t.getPredicate().equals(WorkingData.USES)).map(t -> Link.of(t.getObject())).toList();
        return links.stream().map(Link::graph).toList();
    }
}
