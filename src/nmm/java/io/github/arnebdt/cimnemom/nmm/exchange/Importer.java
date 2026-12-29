package io.github.arnebdt.cimnemom.nmm.exchange;

import de.soptim.opencgmes.cimxml.graph.CimHeaderForm;
import de.soptim.opencgmes.cimxml.sparql.core.CimDatasetGraph;
import io.github.arnebdt.cimnemom.nmm.model.CimXml.Model;
import io.github.arnebdt.cimnemom.nmm.model.CimXml;
import io.github.arnebdt.cimnemom.nmm.model.ModelHeaders;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.TimeSlots;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData.Link;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.register.Dependencies;
import io.github.arnebdt.cimnemom.nmm.register.ExchangeLog;
import io.github.arnebdt.cimnemom.nmm.register.Register;
import io.github.arnebdt.cimnemom.version.Changes;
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
import java.util.stream.Collectors;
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
// [impl->dsn~model-import~2]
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

        /** The time resolutions of the branch. */
        default TimeSlots slots() {
            return TimeSlots.NONE;
        }

        /** Tell if a calculation makes some data of the branch. */
        default boolean isResult(WorkingData data) {
            return false;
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
     * @param sent    the names of the graphs of all models in the request, also without a change
     * @param leftOut the text about changes that the new data does not contain, or null
     */
    public record Plan(List<Step> beside, Step main, List<Register.Entry> entries, Set<Node> data, List<String> sent, String leftOut) {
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
    /** The model that each difference model of the request changes. */
    private final Map<String, String> bases = new HashMap<>();
    /** The difference models whose base is other working data, for example the data of an earlier hour. */
    private final Set<String> fromOtherData = new HashSet<>();
    /** The models that go to the branch. */
    private final List<Candidate> selected = new ArrayList<>();

    /**
     * @param state  the newest commit of the branch
     * @param newest the information about the working data of this commit
     */
    public Importer(State state, Map<Node, WorkingData> newest, CimXml cimXml, Reader reader, Part.Target target, Instant now) {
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
        this.documents = documents;
        register.models(identifiers(documents));
        // The commit contains the received header. It is sufficient if the register does not have the entry.
        for (var data : newest.values()) {
            data.receivedHeader().ifPresent(header -> register.addIfUnknown(Register.Entry.of(
                    NodeFactory.createURI(data.imported()), data.part(), data.revision(), now, ExchangeLog.Type.IMPORT, header)));
        }
        readAll(documents);
        var changes = new Changes();
        for (var model : models.values()) {
            var entry = register.model(model.model().toString());
            if (entry != null) {
                requireSame(model, entry);
            }
            candidates.put(model.model().toString(), new Candidate(model, entry));
        }
        var main = Uuid7.create(now);
        var beside = assignCommits(main, changes);
        var steps = new ArrayList<Step>();
        for (var commit : beside) {
            var step = new Step(commit, new Changes());
            add(commit, step.changes());
            steps.add(step);
        }
        add(main, changes);
        var entries = candidates.values().stream().filter(item -> item.isNew() && !item.isWorkingData()).map(item -> Register.Entry.of(item.model.model(), item.model.part(), item.commit, now,
                ExchangeLog.Type.IMPORT, item.model.header())).toList();
        return new Plan(steps, new Step(main, changes), entries, dataWithLinks(changes),
                candidates.values().stream().map(item -> item.model.part().model().getURI()).distinct().toList(), changesLeftOut());
    }

    /** Tell which changes the new data does not contain. The user of a calculation knows that it replaces its results. */
    private String changesLeftOut() {
        var changes = new ChangesLeftOut(newest.values().stream().filter(data -> reader.access().canRead(data.part().model())).toList(), reader.slots(), reader::isResult);
        for (var candidate : selected) {
            if (candidate.isWorkingData() || !changes.isPossible(candidate.part)) {
                continue;
            }
            var model = candidate.model;
            var start = WorkingData.value(model.header(), model.model(), model.form().start());
            changes.examine(candidate.part, start == null ? null : Part.parseTime(start), firstBase(model),
                    data -> contains(model, new Link(data.part().model(), data.revision())));
        }
        return changes.text(selected.stream().map(candidate -> candidate.part.model()).collect(Collectors.toSet()));
    }

    /** The data from which the difference models of the request start, or null for a full model. */
    private Part firstBase(Model model) {
        var first = bases.get(model.model().toString());
        if (first == null) {
            return null;
        }
        while (bases.containsKey(first)) {
            first = bases.get(first);
        }
        // The first base is a full model of the request, or a model that the server knows.
        return models.containsKey(first) ? models.get(first).part() : Part.of(NodeFactory.createURI(register.model(first).graph())).orElseThrow();
    }

    /** Test if a model starts from an exchanged model with this content, directly or through others. */
    private boolean contains(Model model, Link content) {
        return previousVersions(model.model().toString()).stream().map(register::model).filter(Objects::nonNull).anyMatch(entry -> Dependencies.link(entry).equals(content));
    }

    // Read

    private void readAll(List<CimDatasetGraph> documents) {
        for (var document : documents) {
            if (document.isFullModel()) {
                add(cimXml.full(document, targetOf(document)));
            }
        }
        var waiting = new ArrayList<>(documents.stream().filter(CimDatasetGraph::isDifferenceModel).toList());
        while (!waiting.isEmpty()) {
            VersionException problem = null;
            boolean progress = false;
            for (var document : List.copyOf(waiting)) {
                // The sequence of difference models in an archive is not known. Try again after the others.
                try {
                    var base = base(document);
                    var model = cimXml.difference(document, base, target);
                    requireNoEdit(base, model);
                    add(model);
                    bases.put(model.model().toString(), base.model().toString());
                    if (!base.part().equals(model.part())) {
                        fromOtherData.add(model.model().toString());
                    }
                    waiting.remove(document);
                    progress = true;
                } catch (VersionException e) {
                    problem = e;
                }
            }
            if (!progress) {
                throw problem;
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
                .map(part -> new Part.Target(target.authority(), part.kind())).orElse(target);
    }

    private void add(Model model) {
        // This comes before each comparison. Thus the answer does not tell if the server has the same content.
        if (reader.access().operations(model.part().model().getURI()).size() < 2) {
            throw Access.denied(model.part().model());
        }
        var other = models.putIfAbsent(model.model().toString(), model);
        if (other != null && !(CimXml.isEqualHeader(other.header(), model.header()) && CimXml.isEqual(other.content(), model.content()))) {
            throw differentContent(model.model());
        }
    }

    private static VersionException differentContent(Node model) {
        return new VersionException(Code.MODEL_CONFLICT, "The model " + model + " exists with different content. A new version of a model must have a new IRI.");
    }

    /** Find the model that a difference model changes. */
    private Model base(CimDatasetGraph document) {
        var ids = CimXml.supersedes(document);
        for (var id : ids) {
            if (models.containsKey(id)) {
                return models.get(id);
            }
            var entry = register.model(id);
            // The result contains the content of the base. For hidden data, the answer is the same as for an unknown model.
            if (entry != null && reader.access().canRead(entry.graph())) {
                var graph = NodeFactory.createURI(entry.graph());
                var header = entry.headerGraph();
                return new Model(Part.of(graph).orElseThrow(), entry.node(), CimHeaderForm.of(header, entry.node()).orElseThrow(), header, content(entry));
            }
        }
        throw new VersionException(Code.MODEL_CONFLICT, "The server does not know the model that the difference model "
                + CimXml.model(document) + " supersedes: " + ids);
    }

    private Graph content(Register.Entry entry) {
        var graph = NodeFactory.createURI(entry.graph());
        var current = newest.get(graph);
        return current != null && current.revision().equals(entry.revision()) ? state.graph(graph) : reader.read(entry.revision(), graph);
    }

    /** A difference model does not contain the changes that a person made after its base. They must not disappear. */
    private void requireNoEdit(Model base, Model model) {
        var current = newest.get(base.part().model());
        var entry = register.model(base.model().toString());
        if (current == null || entry == null || !base.part().equals(model.part()) || current.revision().equals(entry.revision())) {
            return;
        }
        // The branch contained this model before, for example after a user combined it with newer data.
        var known = register.model(model.model().toString());
        if (known != null && reader.contains(known.revision())) {
            return;
        }
        if (current.isChanged() && isNewer(model, current)) {
            throw combinable("The working data " + current.part().model() + " changed after the import of the model "
                    + base.model() + ". The difference model does not contain these changes. Make a branch at the commit of this model, import the difference model there, and merge the branches.", start());
        }
    }

    private VersionException combinable(String text, UUID start) {
        return VersionException.combinable(start == null && documents.size() > 1 ? text + " You can also send each file separately." : text, start);
    }

    /**
     * The commit at which a client can import the complete request. All its difference models must change the data of this commit. Otherwise a part of
     * the request would have no effect.
     *
     * @return null if the branch has no such commit. It is also null for full models, because they replace data and do not contain changes.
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
        if (!reader.access().canRead(entry.graph()) || !CimXml.isEqualHeader(model.header(), entry.headerGraph()) || !CimXml.isEqual(model.content(), content(entry))) {
            throw differentContent(model.model());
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
        return isNewer(candidate.model, current);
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

    private static boolean isNewer(Model model, Model other) {
        if (model.values(model.form().previous()).contains(other.model().toString())) {
            return true;
        }
        if (other.values(other.form().previous()).contains(model.model().toString())) {
            return false;
        }
        int versions = ModelHeaders.compareVersions(model.version(), other.version());
        return versions != 0 ? versions > 0 : Objects.toString(created(model), "").compareTo(Objects.toString(created(other), "")) >= 0;
    }

    private static String created(Model model) {
        return WorkingData.value(model.header(), model.model(), model.form().created());
    }

    /**
     * Select the commit for each new model, and restore known models that the branch does not contain.
     *
     * @return the commits beside the branch
     */
    private List<UUID> assignCommits(UUID main, Changes changes) {
        var groups = new LinkedHashMap<Part, List<Candidate>>();
        for (var candidate : candidates.values()) {
            var group = groups.computeIfAbsent(candidate.part, part -> new ArrayList<>());
            int position = 0;
            while (position < group.size() && isNewer(candidate.model, group.get(position).model)) {
                position++;
            }
            group.add(position, candidate);
        }
        var beside = new ArrayList<UUID>();
        groups.forEach((part, group) -> {
            var current = newest.get(part.model());
            requireSameAuthority(part, group, current);
            var last = group.getLast();
            boolean isNewest = replaces(last, current);
            if (isNewest) {
                requireNothingLost(last, group, current);
                selected.add(last);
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

    /** Two difference models can change the same model. Each one contains only its own changes, and the changes of the other one would disappear. */
    // [impl->dsn~difference-model-import~9]
    private void requireNothingLost(Candidate last, List<Candidate> group, WorkingData current) {
        var id = last.model.model().toString();
        if (!bases.containsKey(id)) {
            return;
        }
        var others = Stream.concat(group.stream().map(other -> other.model.model().toString()).filter(bases::containsKey),
                current == null ? Stream.empty() : Stream.ofNullable(current.imported())).filter(other -> !other.equals(id) && !other.equals(bases.get(id))).toList();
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
                            + " also comes from an earlier version, and its changes would disappear. If the sender knows this model, ask for the differences from it. Otherwise make a branch at the commit of the earlier version, import the difference model there, and merge the branches.",
                            current != null && other.equals(current.imported()) ? start() : null);
                });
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
        while (!next.isEmpty()) {
            var version = next.pop();
            if (result.add(version)) {
                Optional.ofNullable(bases.get(version)).ifPresent(next::add);
                var model = models.get(version);
                var entry = model == null ? register.model(version) : null;
                if (model != null) {
                    next.addAll(model.values(model.form().previous()));
                } else if (entry != null) {
                    next.addAll(entry.values(CimHeaderForm::previous));
                }
            }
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

    private void add(UUID commit, Changes changes) {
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
                changes.graphs().putAll(Changes.replace(state, model.part().model(), model.content()).graphs());
                changes.graphs().putAll(Changes.replace(state, model.part().info(),
                        WorkingData.create(model.part(), model.header(), model.model(), !candidate.isWorkingData(), target.authority(), commit,
                                links, indirect, missing)).graphs());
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
