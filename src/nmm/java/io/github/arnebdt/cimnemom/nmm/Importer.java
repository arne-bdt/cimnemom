package io.github.arnebdt.cimnemom.nmm;

import de.soptim.opencgmes.cimxml.sparql.core.CimDatasetGraph;
import io.github.arnebdt.cimnemom.nmm.CimXml.Model;
import io.github.arnebdt.cimnemom.nmm.WorkingData.Link;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.State;
import io.github.arnebdt.cimnemom.version.Uuid7;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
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
// [impl->dsn~model-import~1]
final class Importer {

    /** Reads a graph of any commit. The result is empty if the commit does not contain it. */
    interface Reader {
        Graph read(UUID commit, Node graph);
    }

    /**
     * One new commit.
     *
     * @param changes the changes relative to the newest commit of the branch
     */
    record Step(UUID commit, Changes changes) {
    }

    /**
     * The result of the calculation.
     *
     * @param beside  the commits beside the branch
     * @param main    the commit on the branch. Its changes can be empty.
     * @param entries the new entries of the register
     * @param data    the working data that the client sent, for a validation
     */
    record Plan(List<Step> beside, Step main, List<Register.Entry> entries, Set<Node> data) {
    }

    /** A model of the request that the server does not know, and the commit that will contain it. */
    private static final class Candidate {
        private final Model model;
        private UUID commit;

        private Candidate(Model model) {
            this.model = model;
        }
    }

    private final State state;
    private final Map<Node, WorkingData> newest;
    private final CimXml cimXml;
    private final Reader reader;
    private final Part.Target target;
    private final Instant now;
    private Map<String, Register.Entry> known;
    /** All models of the request, by their identifiers. */
    private final Map<String, Model> models = new LinkedHashMap<>();
    private final Map<String, Candidate> candidates = new LinkedHashMap<>();

    /**
     * @param state  the newest commit of the branch
     * @param newest the information about the working data of this commit
     */
    Importer(State state, Map<Node, WorkingData> newest, CimXml cimXml, Reader reader, Part.Target target, Instant now) {
        this.state = state;
        this.newest = newest;
        this.cimXml = cimXml;
        this.reader = reader;
        this.target = target;
        this.now = now;
    }

    /** The identifiers that the importer needs from the register before it can read the models. */
    static Set<String> identifiers(List<CimDatasetGraph> documents) {
        var ids = new LinkedHashSet<String>();
        for (var document : documents) {
            ids.add(CimXml.model(document).toString());
            ids.addAll(CimXml.supersedes(document));
            document.getModelHeader().find(document.getModelHeader().getModel(), Node.ANY, Node.ANY)
                    .filterKeep(t -> Stream.of(HeaderForm.values()).anyMatch(form -> form.dependency.equals(t.getPredicate())))
                    .forEach(t -> ids.add(CimXml.correctIri(t.getObject()).toString()));
        }
        return ids;
    }

    /** @param known the entries of the register for the {@link #identifiers} */
    Plan plan(List<CimDatasetGraph> documents, Map<String, Register.Entry> known) {
        this.known = new LinkedHashMap<>(known);
        // The commit contains the received header. It is sufficient if the register does not have the entry.
        for (var data : newest.values()) {
            data.receivedHeader().ifPresent(header -> this.known.computeIfAbsent(data.imported(), id -> Register.Entry.of(
                    NodeFactory.createURI(id), data.part(), data.revision(), now, ExchangeLog.Type.IMPORT, header)));
        }
        readAll(documents);
        var changes = new Changes();
        for (var model : models.values()) {
            var entry = this.known.get(model.model().toString());
            if (entry == null) {
                candidates.put(model.model().toString(), new Candidate(model));
            } else {
                requireSame(model, entry);
                restore(model, entry, changes);
            }
        }
        var main = Uuid7.create(now);
        var beside = assignCommits(main);
        var steps = new ArrayList<Step>();
        for (var commit : beside) {
            var step = new Step(commit, new Changes());
            add(commit, step.changes());
            steps.add(step);
        }
        add(main, changes);
        var entries = candidates.values().stream().map(item -> Register.Entry.of(item.model.model(), item.model.part(), item.commit, now,
                ExchangeLog.Type.IMPORT, item.model.header())).toList();
        return new Plan(steps, new Step(main, changes), entries, dataWithLinks(changes));
    }

    // Read

    private void readAll(List<CimDatasetGraph> documents) {
        for (var document : documents) {
            if (document.isFullModel()) {
                add(cimXml.full(document, target));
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

    private void add(Model model) {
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
            var entry = known.get(id);
            if (entry != null) {
                var graph = NodeFactory.createURI(entry.graph());
                var header = entry.headerGraph();
                return new Model(Part.of(graph).orElseThrow(), entry.node(), HeaderForm.of(header, entry.node()).orElseThrow(), header, content(entry));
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
        var entry = known.get(base.model().toString());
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

    // [impl->dsn~model-register~1]
    private void requireSame(Model model, Register.Entry entry) {
        if (!CimXml.isEqualHeader(model.header(), entry.headerGraph()) || !CimXml.isEqual(model.content(), content(entry))) {
            throw differentContent(model.model());
        }
    }

    /** The server knows the model, but this branch possibly does not contain it. */
    private void restore(Model model, Register.Entry entry, Changes changes) {
        var graph = NodeFactory.createURI(entry.graph());
        var current = newest.get(graph);
        if (current != null && (current.revision().equals(entry.revision()) || model.model().toString().equals(current.imported()) || !isNewer(model, current))) {
            return;
        }
        var part = Part.of(graph).orElseThrow();
        changes.graphs().putAll(Changes.replace(state, graph, reader.read(entry.revision(), graph)).graphs());
        changes.graphs().putAll(Changes.replace(state, part.info(), reader.read(entry.revision(), part.info())).graphs());
    }

    // New models

    private static boolean isNewer(Model model, WorkingData current) {
        if (current.imported() == null || model.values(model.form().previous).contains(current.imported())) {
            return true;
        }
        var header = current.receivedHeader();
        if (header.isPresent() && WorkingData.values(header.get(), NodeFactory.createURI(current.imported()), current.form().previous)
                .contains(model.model().toString())) {
            return false;
        }
        return ModelHeaders.compareVersions(model.version(), current.importedVersion()) >= 0;
    }

    private static boolean isNewer(Model model, Model other) {
        if (model.values(model.form().previous).contains(other.model().toString())) {
            return true;
        }
        if (other.values(other.form().previous).contains(model.model().toString())) {
            return false;
        }
        int versions = ModelHeaders.compareVersions(model.version(), other.version());
        return versions != 0 ? versions > 0 : Objects.toString(created(model), "").compareTo(Objects.toString(created(other), "")) >= 0;
    }

    private static String created(Model model) {
        return WorkingData.value(model.header(), model.model(), model.form().created);
    }

    /**
     * Select the commit for each new model.
     *
     * @return the commits beside the branch
     */
    private List<UUID> assignCommits(UUID main) {
        var groups = new LinkedHashMap<Part, List<Candidate>>();
        for (var candidate : candidates.values()) {
            var group = groups.computeIfAbsent(candidate.model.part(), part -> new ArrayList<>());
            int position = 0;
            while (position < group.size() && isNewer(candidate.model, group.get(position).model)) {
                position++;
            }
            group.add(position, candidate);
        }
        var beside = new ArrayList<UUID>();
        groups.forEach((part, group) -> {
            var current = newest.get(part.model());
            requireSameAuthority(group.getLast().model, current);
            boolean isNewest = current == null || isNewer(group.getLast().model, current);
            for (int i = 0; i < group.size(); i++) {
                if (isNewest && i == group.size() - 1) {
                    group.get(i).commit = main;
                    continue;
                }
                if (i == beside.size()) {
                    beside.add(Uuid7.create(now));
                }
                group.get(i).commit = beside.get(i);
            }
        });
        return beside;
    }

    /** The name of a graph contains a short form of the authority. Two authorities could have the same short form. */
    private static void requireSameAuthority(Model model, WorkingData current) {
        var authority = WorkingData.value(model.header(), model.model(), model.form().identity);
        if (current != null && authority != null && current.authority() != null && !authority.equals(current.authority())) {
            throw new VersionException(Code.MODEL_CONFLICT, "The graph " + current.part().model() + " contains the data of " + current.authority()
                    + ", and the new model is from " + authority + ". The server cannot give the two authorities different names.");
        }
    }

    private void add(UUID commit, Changes changes) {
        for (var candidate : candidates.values()) {
            if (candidate.commit.equals(commit)) {
                var model = candidate.model;
                var links = new ArrayList<Link>();
                var missing = new ArrayList<String>();
                for (var id : model.values(model.form().dependency)) {
                    if (candidates.containsKey(id)) {
                        links.add(new Link(candidates.get(id).model.part().model(), candidates.get(id).commit));
                    } else if (known.containsKey(id)) {
                        links.add(new Link(NodeFactory.createURI(known.get(id).graph()), known.get(id).revision()));
                    } else {
                        missing.add(id);
                    }
                }
                changes.graphs().putAll(Changes.replace(state, model.part().model(), model.content()).graphs());
                changes.graphs().putAll(Changes.replace(state, model.part().info(),
                        WorkingData.create(model.part(), model.header(), model.model(), target.authority(), commit, links, missing)).graphs());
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
