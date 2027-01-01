package io.github.arnebdt.cimnemom.nmm.exchange;

import com.fasterxml.jackson.annotation.JsonInclude;
import de.soptim.opencgmes.cimxml.sparql.core.CimDatasetGraph;
import io.github.arnebdt.cimnemom.nmm.access.DatasetTypes;
import io.github.arnebdt.cimnemom.nmm.access.User;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.cache.SchemaCache;
import io.github.arnebdt.cimnemom.nmm.cache.WorkingDataCache;
import io.github.arnebdt.cimnemom.nmm.change.ModelChanges;
import io.github.arnebdt.cimnemom.nmm.model.AppliesTo;
import io.github.arnebdt.cimnemom.nmm.model.CimXml;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.ProfileChoices;
import io.github.arnebdt.cimnemom.nmm.model.Study;
import io.github.arnebdt.cimnemom.nmm.model.Schemas;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.register.ExchangeLog.Result;
import io.github.arnebdt.cimnemom.nmm.register.ExchangeLog.Type;
import io.github.arnebdt.cimnemom.nmm.register.Register;
import io.github.arnebdt.cimnemom.nmm.register.SavingLog.Saving;
import io.github.arnebdt.cimnemom.nmm.register.SavingLog;
import io.github.arnebdt.cimnemom.nmm.saving.SavingImports;
import io.github.arnebdt.cimnemom.nmm.store.CommitOptions;
import io.github.arnebdt.cimnemom.nmm.store.RemoteState;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient.StoreException;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.store.Version;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException.FileProblem;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.web.Access;
import java.io.IOException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.springframework.stereotype.Component;

/** Reads CIMXML models of other systems into a branch. */
// [impl->dsn~cimxml-interface~17]
@Component
public class ModelImport {

    /**
     * How a client wants to import data without a time.
     *
     * @param newest       the identifiers of the models that the user selected as the newest version
     * @param rejectsLater true if the server must reject a file with a time in the future
     * @param omitsOthers  true if the server can leave out the files that are not for the master data
     */
    // [impl->dsn~master-data-sequence~3]
    // [impl->dsn~master-data-later-file~4]
    // [impl->dsn~master-data-wrong-files~6]
    public record Choices(Set<String> newest, boolean rejectsLater, boolean omitsOthers) {
    }

    /**
     * What the answer tells about a file.
     *
     * @param file the name of the file, or null
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Told(String file, String model, Instant scenarioTime) {
    }

    /**
     * The result of an import.
     *
     * @param notNewest the files that did not go to the branch of master data
     * @param later     the files with a time in the future, for a branch of master data without a project
     * @param omitted   the files with profiles that are not in the master data
     * @param outside   the files with a time that is not in the period of the study
     * @param undecided the profiles for which nobody decided what one file applies to in a study
     */
    public record Imported(ModelChanges.Result result, List<Told> notNewest, List<Told> later, List<FileProfiles.Omitted> omitted, List<Told> outside, List<String> undecided) {
    }

    /** The files of a request. */
    public interface Files {
        void read(FileReading.Target target) throws IOException;
    }

    private final Users users;
    private final StoreClient store;
    private final ModelChanges changes;
    private final SchemaCache schemas;
    private final Register register;
    private final WorkingDataCache workingData;
    private final Exchanges exchanges;
    private final FileReading reading;
    private final ImportSequence sequence;
    private final SavingImports imports;
    private final DatasetTypes types;

    public ModelImport(StoreClient store, ModelChanges changes, SchemaCache schemas, Register register, WorkingDataCache workingData, Exchanges exchanges, Users users,
                       FileReading reading, ImportSequence sequence, SavingImports imports, DatasetTypes types) {
        this.types = types;
        this.sequence = sequence;
        this.imports = imports;
        this.reading = reading;
        this.users = users;
        this.store = store;
        this.changes = changes;
        this.schemas = schemas;
        this.register = register;
        this.workingData = workingData;
        this.exchanges = exchanges;
    }

    /** A workflow has its own places. Thus it does not stop the imports of the person who started it. Without a login, all clients are the same user. */
    // [impl->dsn~import-places~1]
    private static String placeOf(User user) {
        return user.isLocal() ? null : user.workflow() == null ? user.name() : "workflow " + user.workflow() + " " + user.name();
    }

    /**
     * Import all models of some files with one commit on the branch.
     *
     * @param shapes  the graph with the shapes that the new data must not violate, or null for no validation
     * @param disable the IRIs of the shapes that the store must ignore, or null
     * @param isLater if true, the result can come before the database contains the commit
     * @param position the place of this import in a sequence of imports
     * @param choices  what the client selects for master data
     */
    // [impl->dsn~import-sequence~1]
    public Imported load(String dataset, Version version, Files files, String mas, String kind, String shapes, List<String> disable, boolean isLater,
                         ImportSequence.Position position, Choices choices) throws IOException {
        if (position.after() != null && version.expected() != null) {
            throw new VersionException(Code.INVALID, "Use only one of the header If-Match and the parameter after. The import before this one changes the newest commit.");
        }
        var user = users.current();
        try (var turn = sequence.enter(user.isLocal() ? "" : user.name(), dataset.toLowerCase(Locale.ROOT), version.branch(), position)) {
            // The import has no place while it waits. Otherwise, the import before it could get none.
            turn.awaitStart();
            Imported result;
            try (var place = reading.enter(placeOf(user), "The import into " + dataset)) {
                turn.start();
                result = load(dataset, version, files, place, turn, mas, kind, shapes, disable, isLater, choices);
            }
            turn.done(result.result().branch());
            return result;
        }
    }

    private Imported load(String dataset, Version version, Files files, FileReading.Place place, ImportSequence.Turn turn, String mas, String kind, String shapes,
                          List<String> disable, boolean isLater, Choices choices) throws IOException {
        return exchanges.record(dataset, Type.IMPORT, users.ownerOf(version.info().author()), record -> {
            if (shapes == null && disable != null) {
                throw new VersionException(Code.INVALID, "The parameter disable needs the parameter shapes.");
            }
            boolean isMasterData = types.hasNoTimes(dataset);
            var target = new Part.Target(mas, Part.Kind.parse(kind));
            var known = version.start(store, dataset);
            var schemasKey = schemas.key(known);
            var cimXml = schemas.of(known);
            files.read(place.files(cimXml));
            var all = place.finish(headers -> {
                var links = links(dataset, version.branch(), known, headers);
                if (!links.problems().isEmpty() && !turn.isFirst()) {
                    // The import before this one can contain the missing model. In the meantime, the threads read the files.
                    turn.awaitBefore();
                    links = links(dataset, version.branch(), version.start(store, dataset), headers);
                }
                // A file with the wrong profile is the more important problem, and the import can omit it. The importer examines the links again.
                return isMasterData ? new ModelLinks(List.of(), id -> false) : links;
            });
            all.models().forEach(model -> record.models.add(CimXml.model(model).toString()));
            var selected = isMasterData ? FileProfiles.select(all, cimXml, target.kind(), workingData.slots(dataset, known.commit()).choices(), choices.omitsOthers(),
                    ids -> readable(dataset, version.branch(), ids)) : new FileProfiles.Selected(all, List.of());
            var received = selected.received();
            if (!selected.omitted().isEmpty()) {
                selected.omitted().forEach(file -> record.models.remove(file.model()));
                record.detail = "The import omitted these files, because their profiles are not in the master data: " + selected.omitted().stream()
                        .map(file -> (file.file() == null ? file.model() : file.file()) + " (" + file.profile() + ")").collect(Collectors.joining(", ")) + ".";
            }
            var later = isMasterData && !changes.hasProject(dataset, version.branch()) ? later(received) : List.<Told>of();
            if (choices.rejectsLater() && !later.isEmpty()) {
                throw laterError(later, received.models().size());
            }
            var inStudy = isMasterData ? FileProfiles.InStudy.NONE : inStudy(dataset, known.commit(), received, cimXml, target.kind());
            var before = turn.awaitBefore();
            if (received.models().isEmpty() && !selected.omitted().isEmpty()) {
                var head = version.start(store, dataset).commit();
                record.result = Result.NO_CHANGE;
                return new Imported(new ModelChanges.Result(head, null), List.of(), later, selected.omitted(), List.of(), List.of());
            }
            var imported = ModelChanges.oneAtATime(dataset, version.branch(), version.expected() != null, () -> {
                while (true) {
                    try {
                        return commit(dataset, version, before, schemasKey, cimXml, received, target, shapes, disable, isLater, record, choices.newest());
                    } catch (SavingLog.KnownModelException e) {
                        // Nothing changed. The next calculation finds the entry of the other import, and waits for it if necessary.
                    }
                }
            });
            var result = imported.result();
            if (result.commit() == null) {
                // The answer tells that the server has the data. This must stay correct. The save can take a long time, thus the import is not in the queue now.
                imports.requireSaved(result.branch());
            }
            record.commit = result.commit() == null ? null : result.commit().id();
            record.result = result.commit() == null ? Result.NO_CHANGE : Result.DONE;
            return new Imported(result, imported.notNewest(), later, selected.omitted(), inStudy.outside(), inStudy.undecided());
        });
    }

    // [impl->dsn~study-outside-files~2]
    private FileProfiles.InStudy inStudy(String dataset, UUID commit, FileReading.Received received, CimXml cimXml, Part.Kind kind) {
        var origin = store.graphOrEmpty(dataset, commit, Study.GRAPH);
        return FileProfiles.inStudy(received, cimXml, kind, workingData.slots(dataset, commit).choices(), Study.source(origin) == null ? null : Study.of(dataset, origin));
    }

    /** The files that apply only later. Master data has no times, thus their data would apply immediately. */
    // [impl->dsn~master-data-later-file~4]
    private static List<Told> later(FileReading.Received received) {
        var now = Instant.now();
        return told(received, IntStream.range(0, received.models().size()), i -> CimXml.time(received.models().get(i)).orElse(null)).filter(file -> file.scenarioTime() != null && file.scenarioTime().isAfter(now)).toList();
    }

    private static Stream<Told> told(FileReading.Received received, IntStream positions, IntFunction<Instant> time) {
        return positions.mapToObj(i -> new Told(received.names().get(i), CimXml.model(received.models().get(i)).toString(), time.apply(i)));
    }

    // [impl->dsn~master-data-later-file~4]
    private static VersionException laterError(List<Told> later, int number) {
        var problems = later.stream().map(file -> new FileProblem(file.file(), file.model(), Code.LATER_TIME, "The scenario time " + file.scenarioTime()
                + " is in the future, but master data applies immediately. Import the file into a project, or import it now.", file.scenarioTime())).toList();
        return new VersionException(Code.LATER_TIME, "").withProblems(number, "model", problems);
    }

    /** The exchanged models that the user can read. */
    private Map<String, Register.Entry> readable(String dataset, String branch, Collection<String> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        var access = users.forChange(dataset, branch);
        var entries = new HashMap<>(register.models(dataset, ids));
        entries.values().removeIf(entry -> !access.canRead(entry.graph()));
        return entries;
    }

    /**
     * Find the difference models whose base nobody knows. This only saves time: the {@link Importer} tests the complete headers again.
     */
    // [impl->dsn~import-links~2]
    private ModelLinks links(String dataset, String branch, RemoteState head, List<CimXml.Header> headers) {
        if (headers.stream().noneMatch(CimXml.Header::isDifference)) {
            return new ModelLinks(headers, id -> false);
        }
        var access = users.forChange(dataset, branch);
        var entries = register.models(dataset, headers.stream().flatMap(header -> header.supersedes().stream()).distinct().toList());
        var links = new ModelLinks(headers, id -> isContentKnown(entries.get(id), access));
        if (links.problems().isEmpty()) {
            return links;
        }
        // Possibly, only the branch knows the model, because an import stopped before it changed the register.
        var present = workingData.of(dataset, head.commit()).values().stream().filter(data -> data.imported() != null && access.canRead(data.part().model()))
                .map(WorkingData::imported).collect(Collectors.toSet());
        return new ModelLinks(headers, id -> present.contains(id) || isContentKnown(entries.get(id), access));
    }

    private static boolean isContentKnown(Register.Entry entry, Access access) {
        return entry != null && !entry.isOnlyInSource() && access.canRead(entry.graph());
    }

    /** Master data keeps no times. In a study, the administrators decide for which profiles a file applies to the whole study. Such a file is a new version. */
    // [impl->dsn~study-whole-period~1]
    private Predicate<Part> withoutTime(String dataset, UUID commit, Schemas schemas) {
        if (types.hasNoTimes(dataset)) {
            return part -> true;
        }
        var choices = workingData.slots(dataset, commit).choices();
        // An independent profile rejects a time, because its file must not contain one.
        return part -> !schemas.isIndependent(part.profile()) && choices.appliesTo(ProfileChoices.deciding(part.kind(), part.profile(), schemas::contains)) == AppliesTo.WHOLE_STUDY;
    }

    /**
     * Read the register, and wait for the unsaved imports of other branches. The commit of such an import can disappear, but the data of this branch
     * would keep a link to it. If this branch contains the commit, the store discards the two imports together.
     */
    // [impl->dsn~import-saving~3]
    private <T> T permanent(String dataset, UUID head, Supplier<T> read, Function<T, Collection<Register.Entry>> entries) {
        return permanent(dataset, imports, register, revision -> store.contains(dataset, head, revision), read, entries);
    }

    static <T> T permanent(String dataset, SavingImports imports, Register register, Predicate<UUID> isInBranch, Supplier<T> read, Function<T, Collection<Register.Entry>> entries) {
        while (true) {
            var result = read.get();
            var revisions = entries.apply(result).stream().map(Register.Entry::revision).distinct().toList();
            var unsaved = revisions.stream().filter(imports::isUnsaved).toList();
            // An import can fail after the reading. This test comes second, because a commit is first unsaved and then lost.
            var lost = revisions.stream().filter(imports::isLost).toList();
            var others = unsaved.stream().filter(revision -> !lost.contains(revision)).filter(isInBranch.negate()).toList();
            if (lost.isEmpty() && others.isEmpty()) {
                return result;
            }
            if (!lost.isEmpty()) {
                register.delete(dataset, lost);
            }
            others.forEach(imports::await);
        }
    }

    private Importer.Reader reader(RemoteState start, Access access) {
        var dataset = start.dataset();
        var head = start.commit();
        return new Importer.Reader() {
            @Override
            public Graph read(UUID commit, Node graph) {
                return store.graphOrEmpty(dataset, commit, graph);
            }

            @Override
            public Map<String, Register.Entry> models(Collection<String> ids) {
                return permanent(dataset, head, () -> register.models(dataset, ids), Map::values);
            }

            @Override
            public List<Register.Entry> exchanged(Node graph) {
                return permanent(dataset, head, () -> register.graphs(dataset, List.of(graph.getURI())), entries -> entries);
            }

            @Override
            public List<Register.Entry> exchanged(Collection<Node> graphs) {
                return permanent(dataset, head, () -> register.graphs(dataset, graphs.stream().map(Node::getURI).toList()), entries -> entries);
            }

            @Override
            public void prepare(Collection<Node> graphs) {
                start.read(graphs);
            }

            @Override
            public Map<Node, WorkingData> data(UUID commit) {
                return workingData.of(dataset, commit);
            }

            @Override
            public boolean contains(UUID commit) {
                return store.contains(dataset, head, commit);
            }

            @Override
            public boolean contains(UUID commit, UUID older) {
                return store.contains(dataset, commit, older);
            }

            @Override
            public List<Commit> changesOf(Node graph, UUID since) {
                return store.changesOf(dataset, head, graph, since);
            }

            @Override
            public Access access() {
                return access;
            }
        };
    }

    /**
     * A temporary branch can disappear with its commits. The register must not refer to them, because a client can send the models again. Also, a
     * difference model must not start from such a model, because its content is unknown.
     *
     * @param present the working data of the branch. Its commits are known.
     */
    // [impl->dsn~edit-session~1]
    private void forgetDiscarded(String dataset, List<CimDatasetGraph> models, Collection<WorkingData> present) {
        var known = present.stream().map(WorkingData::revision).collect(Collectors.toSet());
        var discarded = register.models(dataset, Importer.identifiers(models)).values().stream().filter(entry -> !entry.isOnlyInSource()).map(Register.Entry::revision).distinct().filter(revision -> !known.contains(revision))
                // The store possibly does not have the commit of an import in the background now.
                .filter(revision -> !imports.isUnsaved(revision))
                .filter(revision -> !store.contains(dataset, revision, revision)).toList();
        if (!discarded.isEmpty()) {
            register.delete(dataset, discarded);
        }
    }

    /** @param before a commit that the branch must contain, or null */
    private Imported commit(String dataset, Version version, UUID before, SchemaCache.Key schemasKey, CimXml cimXml, FileReading.Received received,
                            Part.Target target, String shapes, List<String> disable, boolean isLater, Exchanges.Exchange record, Set<String> selected) {
        var models = received.models();
        var start = version.start(store, dataset);
        var head = start.commit();
        if (before != null && !before.equals(head) && !store.contains(dataset, head, before)) {
            throw ImportSequence.lost();
        }
        if (!schemas.key(start).equals(schemasKey)) {
            throw new VersionException(Code.MODEL_CONFLICT, "A different client changed the schemas during the import. Send the files again.");
        }
        var newest = workingData.of(dataset, head);
        forgetDiscarded(dataset, models, newest.values());
        var plan = new Importer(start, newest, cimXml, reader(start, users.forChange(dataset, version.branch())), target.withoutTime(withoutTime(dataset, head, cimXml.schemas())),
                Instant.now().truncatedTo(ChronoUnit.MILLIS), selected).plan(received);
        var notNewest = notNewest(plan, received);
        users.requireAnyChange(dataset, version.branch(), plan.names());
        if (plan.main().changes().isEmpty() && shapes == null && version.expected() != null) {
            var last = store.head(dataset, version.branch());
            if (!last.equals(head)) {
                throw new VersionException(Code.PRECONDITION_FAILED, "The newest commit of the branch is " + last + ", and not " + head);
            }
        }
        var options = CommitOptions.NONE.withId(plan.main().commit());
        if (shapes != null) {
            options = options.withShapes(shapes, plan.data(), disable);
        }
        var info = version.info("Import " + (models.size() == 1 ? models.getFirst().getModelHeader().getModel() : models.size() + " models"));
        // The commits beside the branch come first. If the main commit fails, nobody can see them.
        Commit older = null;
        if (!plan.beside().isEmpty()) {
            var olderInfo = new Commit.Info(info.author(), "Older versions: " + info.message().substring(0, Math.min(info.message().length(), 1000)));
            var steps = new LinkedHashMap<UUID, Changes>();
            plan.beside().forEach(step -> steps.put(step.commit(), step.changes()));
            older = changes.commitBeside(dataset, version.branch(), head, olderInfo, steps);
        }
        ModelChanges.Result result;
        if (plan.main().changes().isEmpty() && shapes == null) {
            if (older != null) {
                // The new entries of the register must not refer to a commit that can disappear.
                imports.requireSaved(head);
            }
            result = new ModelChanges.Result(head, null);
        } else if (isLater && !plan.main().changes().isEmpty() && plan.beside().isEmpty() && !version.selector().isTemporary()) {
            var saving = new Saving(dataset, version.branch(), head, plan.main().commit(), users.ownerOf(info.author()), ImportText.of(plan.sent(), target.authority(), received.names()));
            return new Imported(commitLater(saving, info, plan, options, record), notNewest, List.of(), List.of(), List.of(), List.of());
        } else {
            result = changes.commit(dataset, version.branch(), head, info, plan.main().changes(), options);
        }
        imports.add(dataset, plan.entries());
        return new Imported(result.commit() == null && older != null ? new ModelChanges.Result(head, older) : result, notNewest, List.of(), List.of(), List.of(), List.of());
    }

    /** One archive can contain the same model two times. Then the answer names the two files. */
    // [impl->dsn~master-data-sequence~3]
    private static List<Told> notNewest(Importer.Plan plan, FileReading.Received received) {
        var times = new HashMap<String, Instant>();
        plan.notNewest().forEach(model -> times.put(model.model().toString(), model.time()));
        return told(received, IntStream.range(0, received.models().size()).filter(i -> times.containsKey(CimXml.model(received.models().get(i)).toString())),
                i -> times.get(CimXml.model(received.models().get(i)).toString())).toList();
    }

    /** The row and the entries of the register come before the commit. Thus a restart of this service does not lose the import. */
    // [impl->dsn~import-saving~3]
    ModelChanges.Result commitLater(Saving saving, Commit.Info info, Importer.Plan plan, CommitOptions options, Exchanges.Exchange record) {
        var dataset = saving.dataset();
        var isStarted = new AtomicBoolean();
        try {
            var result = changes.commitLater(dataset, saving.branch(), saving.before(), info, plan.main().changes(), options, () -> {
                imports.start(saving, record.models, plan.entries(), record.detail);
                isStarted.set(true);
            });
            if (isStarted.get()) {
                record.isLogged = true;
                imports.follow(saving);
            } else {
                // A mandatory rule set applies to the branch.
                imports.add(dataset, plan.entries());
            }
            return result;
        } catch (RuntimeException | Error e) {
            // Without this, for example after a lack of memory, nobody would end the import.
            if (isStarted.get()) {
                if (e instanceof VersionException || e instanceof StoreException answer && answer.isRejection()) {
                    imports.cancel(saving);
                } else {
                    // Possibly, the store has the commit, and only its answer is lost. The store tells this later.
                    record.isLogged = true;
                    imports.follow(saving);
                }
            }
            throw e;
        }
    }
}
