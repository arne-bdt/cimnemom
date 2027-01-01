package io.github.arnebdt.cimnemom.nmm.study;

import io.github.arnebdt.cimnemom.data.GraphCopies;
import io.github.arnebdt.cimnemom.nmm.cache.WorkingDataCache;
import io.github.arnebdt.cimnemom.nmm.context.Contexts;
import io.github.arnebdt.cimnemom.nmm.context.Roles;
import io.github.arnebdt.cimnemom.nmm.model.AppliesTo;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.ProfileChoices;
import io.github.arnebdt.cimnemom.nmm.model.Schemas;
import io.github.arnebdt.cimnemom.nmm.model.Study;
import io.github.arnebdt.cimnemom.nmm.model.TimeSlots;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData.Link;
import io.github.arnebdt.cimnemom.nmm.register.Dependencies;
import io.github.arnebdt.cimnemom.nmm.register.Register;
import io.github.arnebdt.cimnemom.nmm.saving.SavingImports;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.springframework.stereotype.Component;

/** Selects the data with times of a different study for a new study. */
// [impl->dsn~study-timed-data~2]
@Component
class TimedDataSource {

    /**
     * @param graphs the graphs that the store copies
     * @param infos  the information about the data, by the names of its graphs
     * @param models the entries for the register, from new to old
     */
    record Selected(GraphCopies.Source graphs, Map<Node, Graph> infos, List<Register.Entry> models) {
    }

    private final StoreClient store;
    private final Contexts contexts;
    private final WorkingDataCache workingData;
    private final Register register;
    private final Roles roles;
    private final SavingImports imports;

    TimedDataSource(StoreClient store, Contexts contexts, WorkingDataCache workingData, Register register, Roles roles, SavingImports imports) {
        this.store = store;
        this.contexts = contexts;
        this.workingData = workingData;
        this.register = register;
        this.roles = roles;
        this.imports = imports;
    }

    /**
     * @param study     the new study
     * @param copied    the data from the master data
     * @param choices   the choices of the new study
     * @param id        the first commit of the new study
     */
    Selected select(Study study, Contexts.Selection copied, ProfileChoices choices, Set<String> omit, Schemas schemas, UUID id) {
        var name = study.timedData().study();
        var commit = study.timedData().commit();
        imports.requireSaved(commit);
        var authorities = copied.data().values().stream().filter(data -> data.part().kind() == Part.Kind.GRID).map(WorkingData::authority).collect(Collectors.toSet());
        // A result belongs to the grid of the other study. Thus only a new calculation gives it.
        Predicate<WorkingData> isWanted = data -> TimeSlots.hasTime(data) && !omit.contains(data.part().profile())
                && authorities.contains(data.authority()) && !roles.isResult(name, commit, data);
        var found = contexts.between(name, new Selector(null, commit, null, null), commit, List.of(), study.start(), study.end());
        var data = new LinkedHashMap<Node, WorkingData>();
        found.data().values().stream().filter(isWanted).forEach(item -> data.put(item.part().model(), item));
        if (data.isEmpty()) {
            throw new VersionException(Code.NOT_FOUND, "The study " + name + " has no data with times for these authorities from " + study.start() + " to " + study.end() + ".");
        }
        data.values().stream().map(item -> item.part().profile()).filter(profile -> !schemas.contains(profile)).findFirst().ifPresent(profile -> {
            throw schemas.missing("the profile " + profile);
        });
        // [impl->dsn~profile-choices~1]
        data.values().stream().filter(item -> choices.appliesTo(item.part().profile()) == AppliesTo.WHOLE_STUDY).findFirst().ifPresent(item -> {
            throw new VersionException(Code.INVALID, "The study " + name + " has times for the profile " + item.part().profile() + ", but in the new study, one file of this profile applies to the whole study. "
                    + "Leave out this profile, or change the choice in the master data.");
        });
        var models = StudyCopy.entries(register, imports, name, data, null, id);
        // The data possibly names data that only the other study contains.
        var others = register.graphs(name, copied.data().keySet().stream().map(Node::getURI).toList());
        others.stream().map(StudyCopy::onlyInSource).forEach(models::add);

        var newest = store.graphs(name, commit).keySet();
        var graphs = new LinkedHashMap<Node, UUID>();
        data.forEach((graph, item) -> {
            if (!found.isNewest(item)) {
                graphs.put(graph, item.revision());
            } else if (newest.contains(graph)) {
                graphs.put(graph, commit);
            }
        });
        var isSame = isSame(study, copied, others);
        var onlyInSource = StudyCopy.onlyInSource(models);
        var infos = new HashMap<Node, Graph>();
        data.values().forEach(item -> {
            var exact = Dependencies.exact(item, Map.of());
            var links = found.dependencies().links(item).stream().map(link -> {
                var used = Dependencies.exact(link, exact);
                boolean isCopied = data.containsKey(used.graph()) ? data.get(used.graph()).revision().equals(used.revision()) : isSame.test(used);
                return isCopied ? new Link(link.graph(), id) : used;
            }).toList();
            infos.put(item.part().info(), StudyCopy.info(item, id, links, found.dependencies().unknown(item), onlyInSource));
        });
        return new Selected(new GraphCopies.Source(name, graphs), infos, models);
    }

    /**
     * Tell if the grid of the new study has the content that a link in the other study names. The commits are different, but the exchanged model can be
     * the same. Without an exchange, the two studies can be copies of the same master data.
     */
    private Predicate<Link> isSame(Study study, Contexts.Selection copied, List<Register.Entry> others) {
        var names = new HashMap<Link, Set<String>>();
        others.forEach(entry -> names.computeIfAbsent(Dependencies.link(entry), link -> new HashSet<>()).add(entry.model()));
        var known = register.models(study.source(), new ArrayList<>(names.values().stream().flatMap(Set::stream).distinct().toList()));
        var name = study.timedData().study();
        var origin = Study.of(name, store.graphOrEmpty(name, study.timedData().commit(), Study.GRAPH));
        var copies = new HashMap<UUID, Boolean>();
        var answers = new HashMap<Link, Boolean>();
        return used -> answers.computeIfAbsent(used, link -> {
            var mine = copied.data().get(link.graph());
            if (mine == null) {
                return false;
            }
            if (names.getOrDefault(link, Set.of()).stream().map(known::get).anyMatch(entry -> entry != null && entry.revision().equals(mine.revision()))) {
                return true;
            }
            if (!origin.source().equalsIgnoreCase(study.source()) || !store.exists(name, link.revision())
                    || !copies.computeIfAbsent(link.revision(), commit -> store.commit(name, commit).graphs().contains(Study.GRAPH.getURI()))) {
                return false;
            }
            var before = workingData.of(study.source(), origin.sourceCommit()).get(link.graph());
            return before != null && before.revision().equals(mine.revision());
        });
    }
}
