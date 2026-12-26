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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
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

        /** Test if the history of the branch contains a commit. */
        boolean contains(UUID commit);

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
     */
    public record Plan(List<Step> beside, Step main, List<Register.Entry> entries, Set<Node> data, List<String> sent) {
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
        this.register = new Dependencies(reader::models);
    }

    /** The identifiers in the headers. One request to the register is quicker than many. */
    private static Set<String> identifiers(List<CimDatasetGraph> documents) {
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
        var entries = candidates.values().stream().filter(Candidate::isNew).map(item -> Register.Entry.of(item.model.model(), item.model.part(), item.commit, now,
                ExchangeLog.Type.IMPORT, item.model.header())).toList();
        return new Plan(steps, new Step(main, changes), entries, dataWithLinks(changes),
                candidates.values().stream().map(item -> item.model.part().model().getURI()).distinct().toList());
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
        boolean isEdited = current.receivedHeader().isEmpty();
        if (isEdited && isNewer(model, current)) {
            throw new VersionException(Code.MODEL_CONFLICT, "The working data " + current.part().model() + " changed after the import of the model "
                    + base.model() + ". The difference model does not contain these changes. Import it into a different branch, and merge the branches.");
        }
    }

    // Known models

    // [impl->dsn~model-register~2]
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
        if (current == null) {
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

    private void add(UUID commit, Changes changes) {
        for (var candidate : candidates.values()) {
            if (candidate.isNew() && candidate.commit.equals(commit)) {
                var model = candidate.model;
                var links = new ArrayList<Link>();
                var exported = new ArrayList<Register.Entry>();
                var missing = new ArrayList<String>();
                for (var id : model.values(model.form().dependency())) {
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
                var indirect = register.exact(exported).entrySet().stream().map(item -> new Link(item.getKey(), item.getValue())).toList();
                changes.graphs().putAll(Changes.replace(state, model.part().model(), model.content()).graphs());
                changes.graphs().putAll(Changes.replace(state, model.part().info(),
                        WorkingData.create(model.part(), model.header(), model.model(), target.authority(), commit, links, indirect, missing)).graphs());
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
