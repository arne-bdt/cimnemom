package io.github.arnebdt.cimnemom.nmm;

import io.github.arnebdt.cimnemom.nmm.Context.Chosen;
import io.github.arnebdt.cimnemom.nmm.Context.LeftOut;
import io.github.arnebdt.cimnemom.nmm.Context.Missing;
import io.github.arnebdt.cimnemom.nmm.Part.Kind;
import io.github.arnebdt.cimnemom.nmm.WorkingData.Link;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.springframework.stereotype.Component;

/** Selects the working data for a request. */
// [impl->dsn~context-resolution~2]
@Component
class Contexts {

    private static final int TIMES_IN_MESSAGE = 10;

    private final StoreClient store;
    private final WorkingDataCache cache;
    private final Register register;
    private final Set<String> results;

    Contexts(StoreClient store, WorkingDataCache cache, Register register, NmmSettings settings) {
        this.store = store;
        this.cache = cache;
        this.register = register;
        this.results = Set.copyOf(settings.resultProfiles());
    }

    /** Test if a calculation makes data with this profile. */
    boolean isResult(WorkingData data) {
        return data.part().kind() == Kind.GRID && results.contains(data.part().profile());
    }

    Context resolve(String dataset, ContextRequest request) {
        return resolve(dataset, request, store.resolve(dataset, request.selector()));
    }

    Context resolve(String dataset, ContextRequest request, UUID commit) {
        return new Resolution(dataset, request, commit).resolve();
    }

    /** The calculation of one context. */
    private final class Resolution {

        private final String dataset;
        private final ContextRequest request;
        private final UUID commit;
        /** All working data at the commit of the request. */
        private final Map<Node, WorkingData> newest;
        private final Dependencies dependencies;
        /** Results that inputs use. They must agree with the context also. */
        private final Map<Node, WorkingData> usedResults = new LinkedHashMap<>();
        /** The selected data, by purpose, profile and authority. */
        private final Map<String, Chosen> chosen = new LinkedHashMap<>();
        private final Map<Node, LeftOut> leftOut = new LinkedHashMap<>();
        private final Set<Missing> missing = new LinkedHashSet<>();
        /** The data whose links the service follows at this time. Incorrect files can contain a circle. */
        private final Set<Node> open = new HashSet<>();
        private Instant time;

        private Resolution(String dataset, ContextRequest request, UUID commit) {
            this.dataset = dataset;
            this.request = request;
            this.commit = commit;
            this.newest = cache.of(dataset, commit);
            // Without the parameter asOf, the register contains the complete knowledge.
            this.dependencies = new Dependencies(ids -> {
                var found = register.models(dataset, ids);
                found.values().removeIf(entry -> !isKnown(entry));
                return found;
            });
        }

        private Context resolve() {
            if (!request.models().isEmpty()) {
                exchangedModels();
            } else {
                time = scenarioTime();
                var candidates = candidates();
                if (request.version() != null) {
                    exchangedVersion(candidates);
                } else if (request.start() != null) {
                    startFrom(request.start(), candidates);
                } else {
                    newestInputs(candidates);
                }
            }
            return new Context(commit, time, chosen(), List.copyOf(leftOut.values()), List.copyOf(missing));
        }

        // The candidates

        /** If the client gives no scenario time, there must be only one. */
        private Instant scenarioTime() {
            if (request.scenarioTime() != null) {
                return request.scenarioTime();
            }
            var grids = newest.values().stream().filter(data -> data.part().kind() == Kind.GRID && data.start() != null && isRequested(data)).toList();
            var exact = times(grids.stream().filter(data -> !data.hasPeriod()));
            var times = exact.isEmpty() ? times(grids.stream()) : exact;
            if (times.size() > 1) {
                throw new VersionException(Code.INVALID, "The dataset contains more than one scenario time. Use the parameter scenarioTime. " + text(times));
            }
            return times.isEmpty() ? null : times.getFirst();
        }

        private static List<Instant> times(Stream<WorkingData> data) {
            return data.map(WorkingData::start).filter(Objects::nonNull).distinct().sorted().toList();
        }

        /** The newest times are the most important ones. */
        private static String text(List<Instant> times) {
            var last = times.subList(Math.max(0, times.size() - TIMES_IN_MESSAGE), times.size());
            return "The " + (last.size() < times.size() ? "last " : "") + "times are " + last + ".";
        }

        private boolean isRequested(WorkingData data) {
            return request.authorities().isEmpty() || request.authorities().contains(data.authority());
        }

        /**
         * The data of the authorities at the scenario time. If more than one period contains the time, the period with the last
         * start applies.
         */
        private List<WorkingData> candidates() {
            var candidates = new LinkedHashMap<String, WorkingData>();
            newest.values().stream().filter(data -> data.part().kind() == Kind.GRID && isRequested(data) && data.covers(time))
                    .sorted(Comparator.comparing(WorkingData::start, Comparator.nullsFirst(Comparator.naturalOrder())))
                    .forEach(data -> candidates.put(data.part().series(), data));
            for (var authority : request.authorities()) {
                if (candidates.values().stream().noneMatch(data -> authority.equals(data.authority()))) {
                    var times = times(newest.values().stream().filter(data -> authority.equals(data.authority())));
                    throw new VersionException(Code.NOT_FOUND, "The authority " + authority + " has no data"
                            + (times.isEmpty() ? ". The authorities are " + newest.values().stream().map(WorkingData::authority)
                                    .filter(Objects::nonNull).distinct().sorted().toList() + "." : " at " + time + ". " + text(times)));
                }
            }
            return List.copyOf(candidates.values());
        }

        // The three types of start

        /** Take the newest inputs, and add the results that agree with them. */
        private void newestInputs(List<WorkingData> candidates) {
            var inputs = candidates.stream().filter(data -> !isResult(data)).toList();
            var displaced = displaced(inputs);
            // A link is more important than the scenario time. Thus the linked data comes first.
            for (var data : inputs) {
                if (!displaced.containsKey(data)) {
                    links(data, Map.of(), false, "used by " + data.part().model());
                }
            }
            for (var data : inputs) {
                if (displaced.containsKey(data)) {
                    leaveOut(data, "A link selects " + displaced.get(data) + ".", false);
                } else {
                    choose(data, "the newest input");
                }
            }
            candidates.stream().filter(Contexts.this::isResult).forEach(data -> usedResults.putIfAbsent(data.part().model(), data));
            if (!request.authorities().isEmpty()) {
                addResults(results());
                if (chosen.isEmpty()) {
                    // The authority has only results, for example a coordinator that merges the grids.
                    results().stream().filter(data -> leftOut.containsKey(data.part().model())).findFirst().ifPresent(this::requireResult);
                }
                addNeighbours();
            } else {
                addOtherKinds();
                addResults(results());
            }
        }

        private List<WorkingData> results() {
            return List.copyOf(usedResults.values());
        }

        /**
         * Find the inputs that the context does not need, because a link of a different input selects data for a different time.
         *
         * @return the inputs and the data that replaces them
         */
        private Map<WorkingData, Node> displaced(List<WorkingData> inputs) {
            var displaced = Map.<WorkingData, Node>of();
            // Data that is not in the context cannot displace other data. Thus try again after each change.
            for (int i = 0; i <= inputs.size(); i++) {
                var used = new HashMap<String, Set<Node>>();
                var done = new HashSet<Node>();
                for (var data : inputs) {
                    if (!displaced.containsKey(data)) {
                        collect(data, used, done);
                    }
                }
                var next = new LinkedHashMap<WorkingData, Node>();
                for (var data : inputs) {
                    var others = used.getOrDefault(data.part().series(), Set.of());
                    if (!others.isEmpty() && !others.contains(data.part().model())) {
                        next.put(data, others.iterator().next());
                    }
                }
                if (next.equals(displaced)) {
                    break;
                }
                displaced = next;
            }
            return displaced;
        }

        /** Collect the names of all data that some data uses. */
        private void collect(WorkingData data, Map<String, Set<Node>> used, Set<Node> done) {
            if (done.add(data.part().model())) {
                for (var link : dependencies.links(data)) {
                    var target = newest(link);
                    if (target != null && !isResult(target)) {
                        used.computeIfAbsent(target.part().series(), series -> new LinkedHashSet<>()).add(target.part().model());
                        collect(target, used, done);
                    }
                }
            }
        }

        /** The newest content. If this branch never contained the data, use the content that the link selects. */
        private WorkingData newest(Link link) {
            var current = newest.get(link.graph());
            if (current != null) {
                return current;
            }
            boolean isDeleted = store.changes(dataset, commit, link.part().info()).contains(link.revision());
            return isDeleted ? null : at(link);
        }

        private void requireResult(WorkingData data) {
            throw new VersionException(Code.MODEL_CONFLICT, "The context has no inputs, and the result " + data.part().model() + " does not agree with the newest data: "
                    + leftOut.get(data.part().model()).reason() + " To use this result with its inputs, set start=" + data.part().profile() + ".");
        }

        /** Take the newest data of one profile and exactly the commits that it used. */
        private void startFrom(String profile, List<WorkingData> candidates) {
            var starts = candidates.stream().filter(data -> data.part().profile().equals(profile)).toList();
            if (starts.isEmpty()) {
                throw new VersionException(Code.NOT_FOUND, "The authorities have no data with the profile " + profile + " at " + time + ".");
            }
            for (var data : starts) {
                links(data, Map.of(), true, "used by " + data.part().model());
                choose(data, "the start");
            }
            addResults(candidates.stream().filter(data -> !starts.contains(data)).toList());
            if (request.authorities().isEmpty()) {
                addOtherKinds();
            } else {
                addNeighbours();
            }
        }

        private void exchangedVersion(List<WorkingData> candidates) {
            var graphs = candidates.stream().map(data -> data.part().model().getURI()).toList();
            var entries = new LinkedHashMap<String, Register.Entry>();
            register.graphs(dataset, graphs).stream().filter(entry -> request.version().equals(entry.version())).filter(this::isKnown)
                    .forEach(entry -> entries.putIfAbsent(entry.graph(), entry));
            if (entries.isEmpty()) {
                throw new VersionException(Code.NOT_FOUND, "No exchanged model of the authorities has the version " + request.version() + ".");
            }
            exchanged(entries.values());
        }

        private void exchangedModels() {
            var entries = dependencies.models(request.models());
            for (var id : request.models()) {
                if (!entries.containsKey(id)) {
                    throw new VersionException(Code.NOT_FOUND, "The server does not know the model " + id + ".");
                }
            }
            exchanged(entries.values());
        }

        private boolean isKnown(Register.Entry entry) {
            return request.selector().asOf() == null || !entry.time().isAfter(request.selector().asOf());
        }

        private void exchanged(Collection<Register.Entry> entries) {
            for (var entry : entries) {
                var data = at(Dependencies.link(entry));
                if (data == null) {
                    throw new VersionException(Code.NOT_FOUND, "The store does not contain the commit " + entry.revision() + " of the model " + entry.model() + ".");
                }
                time = time == null ? data.start() : time;
                links(data, dependencies.exact(List.of(entry)), true, "used by " + entry.model());
                choose(data, "the exchanged model " + entry.model());
            }
        }

        // Dependencies

        /**
         * Select all data that some data uses, directly or indirectly.
         *
         * @param fromUser the exact commits that the user of this data gives
         * @param isExact  if true, use the commits in the links. Otherwise, use the newest content.
         */
        private void links(WorkingData data, Map<Node, UUID> fromUser, boolean isExact, String reason) {
            if (!open.add(data.part().model())) {
                return;
            }
            var exact = Dependencies.exact(data, fromUser);
            for (var link : dependencies.links(data)) {
                var target = isExact ? at(Dependencies.exact(link, exact)) : newest(link);
                if (target != null && !isExact && isResult(target)) {
                    usedResults.putIfAbsent(target.part().model(), target);
                } else if (target == null) {
                    missing.add(new Missing(data, link.graph().getURI()));
                } else if (!isChosen(target)) {
                    links(target, exact, isExact, "used by " + target.part().model());
                    if (!open.contains(target.part().model())) {
                        choose(target, reason);
                    }
                }
            }
            open.remove(data.part().model());
        }

        private WorkingData at(Link link) {
            var current = newest.get(link.graph());
            return current != null && current.revision().equals(link.revision()) ? current : cache.of(dataset, link.revision(), link.graph());
        }

        private void choose(WorkingData data, String reason) {
            var known = chosen.get(data.part().series());
            if (known != null) {
                if (known.data().part().equals(data.part()) && known.data().revision().equals(data.revision())) {
                    return;
                }
                throw new VersionException(Code.MODEL_CONFLICT, "The context needs two versions of the same data: " + text(known.data()) + " is " + known.reason()
                        + ", and " + text(data) + " is " + reason + ". Select fewer authorities, or use the parameter start or model.");
            }
            chosen.put(data.part().series(), new Chosen(data, isNewest(data), reason, null, null));
            dependencies.unknown(data).forEach(id -> missing.add(new Missing(data, id)));
        }

        private static String text(WorkingData data) {
            var version = data.receivedHeader().isEmpty() ? "" : data.importedVersion() == null ? "" : ", version " + data.importedVersion();
            return data.part().profile() + " of " + (data.authority() == null ? data.part().owner() : data.authority()) + version
                    + " (commit " + data.revision() + ")";
        }

        private boolean isNewest(WorkingData data) {
            var current = newest.get(data.part().model());
            return current != null && current.revision().equals(data.revision());
        }

        // Data that must agree with the selected data

        /** Add the data whose links agree with the context. The sequence is not known, thus try again after each success. */
        private void addResults(List<WorkingData> candidates) {
            var waiting = new ArrayList<>(candidates);
            waiting.removeIf(this::isChosen);
            var reasons = new HashMap<WorkingData, String>();
            for (boolean progress = true; progress && !waiting.isEmpty(); ) {
                progress = false;
                for (var data : List.copyOf(waiting)) {
                    var addition = new LinkedHashMap<String, WorkingData>();
                    var problem = disagreement(data, Map.of(), addition, new HashSet<>());
                    if (problem == null) {
                        addition.values().forEach(item -> choose(item, item == data ? "a result that agrees with the inputs" : "used by " + data.part().model()));
                        waiting.remove(data);
                        progress = true;
                    } else {
                        reasons.put(data, problem);
                    }
                }
            }
            waiting.forEach(data -> {
                var known = chosen.get(data.part().series());
                if (known == null) {
                    leaveOut(data, reasons.get(data), isResult(data));
                } else {
                    leaveOut(data, "The context contains " + text(known.data()) + ": " + known.reason() + ".", false);
                }
            });
        }

        private boolean isChosen(WorkingData data) {
            var known = chosen.get(data.part().series());
            return known != null && known.data().part().equals(data.part()) && known.data().revision().equals(data.revision());
        }

        /** One step of the search. The same data can have different exact commits below it. */
        private record Step(Node graph, UUID revision, Map<Node, UUID> exact) {
        }

        /**
         * Find the reason why some data does not agree with the context.
         *
         * @param fromUser the exact commits that the user of this data gives
         * @param addition the data that the context then also needs
         * @return null if the data agrees
         */
        private String disagreement(WorkingData data, Map<Node, UUID> fromUser, Map<String, WorkingData> addition, Set<Step> visited) {
            var exact = Dependencies.exact(data, fromUser);
            if (!visited.add(new Step(data.part().model(), data.revision(), exact))) {
                return null;
            }
            var known = chosen.get(data.part().series());
            if (known != null && !isChosen(data)) {
                return "It uses " + text(data) + ", and the context contains " + text(known.data()) + ".";
            }
            if (known == null && !isNewest(data)) {
                return "It uses " + text(data) + (newest.containsKey(data.part().model()) ? ", and there is newer data." : ", and the dataset does not contain this data now.");
            }
            var other = addition.get(data.part().series());
            if (other != null && !other.part().equals(data.part())) {
                return "It uses " + text(data) + " and also " + text(other) + ".";
            }
            var unknown = dependencies.unknown(data);
            if (!unknown.isEmpty() && isResult(data)) {
                return "It needs a model that the server does not know: " + unknown + ".";
            }
            // Also examine the links of the selected data. A result is incorrect if one of its indirect inputs changed.
            for (var used : dependencies.links(data)) {
                var link = Dependencies.exact(used, exact);
                var target = at(link);
                if (target == null) {
                    return "It uses " + link.graph() + " from the commit " + link.revision() + ", and the server does not have it.";
                }
                var problem = disagreement(target, exact, addition, visited);
                if (problem != null) {
                    return problem;
                }
            }
            if (known != null) {
                return null;
            }
            addition.put(data.part().series(), data);
            return null;
        }

        /** Add data without a scenario time of its own that refers to the grids in the context, for example contingencies. */
        // [impl->dsn~context-neighbours~1]
        private void addNeighbours() {
            boolean progress = true;
            while (progress) {
                progress = false;
                var found = new LinkedHashMap<String, WorkingData>();
                newest.values().stream().filter(data -> data.part().kind() == Kind.GRID && data.hasPeriod() && data.covers(time) && !isResult(data))
                        .filter(data -> !chosen.containsKey(data.part().series()) && !leftOut.containsKey(data.part().model()))
                        .filter(data -> dependencies.links(data).stream().anyMatch(link -> link.part().kind() == Kind.GRID))
                        .filter(data -> dependencies.links(data).stream().allMatch(link -> {
                            var target = chosen.get(link.part().series());
                            return target != null && target.data().part().equals(link.part());
                        }))
                        .sorted(Comparator.comparing(WorkingData::start, Comparator.nullsFirst(Comparator.naturalOrder())))
                        .forEach(data -> found.put(data.part().series(), data));
                for (var data : found.values()) {
                    choose(data, "data that refers to the selected data");
                    progress = true;
                }
            }
        }

        /** Without a selected authority, the context also contains all boundaries and all common data. */
        private void addOtherKinds() {
            var found = new LinkedHashMap<String, WorkingData>();
            Predicate<WorkingData> isPossible = data -> data.start() == null || time == null || !data.start().isAfter(time);
            newest.values().stream().filter(data -> data.part().kind() != Kind.GRID && !chosen.containsKey(data.part().series()))
                    .sorted(Comparator.<WorkingData, Boolean>comparing(isPossible::test)
                            .thenComparing(WorkingData::start, Comparator.nullsFirst(Comparator.naturalOrder())))
                    .forEach(data -> found.put(data.part().series(), data));
            found.values().forEach(data -> {
                if (!chosen.containsKey(data.part().series())) {
                    links(data, Map.of(), false, "used by " + data.part().model());
                    choose(data, "all " + data.part().kind().toString().toLowerCase(Locale.ROOT) + " data");
                }
            });
        }

        private void leaveOut(WorkingData data, String reason, boolean isResult) {
            leftOut.put(data.part().model(), new LeftOut(data, reason, isResult, null, null));
        }

        // The exchanged models

        /** Add the exchanged model and the exact links to each item. */
        private List<Chosen> chosen() {
            var graphs = Stream.concat(chosen.values().stream().map(Chosen::data), leftOut.values().stream().map(LeftOut::data))
                    .map(data -> data.part().model().getURI()).distinct().toList();
            var entries = register.graphs(dataset, graphs).stream().filter(this::isKnown).collect(Collectors.groupingBy(Dependencies::link));
            var current = new HashMap<Node, WorkingData>();
            chosen.values().forEach(item -> current.put(item.data().part().model(), item.data()));
            leftOut.replaceAll((graph, item) -> {
                var model = entry(entries, item.data(), current);
                return new LeftOut(item.data(), item.reason(), item.isResult(), model, Context.Links.of(dependencies, item.data(), model, current));
            });
            return chosen.values().stream().map(item -> {
                var model = entry(entries, item.data(), current);
                return new Chosen(item.data(), item.isNewest(), item.reason(), model, Context.Links.of(dependencies, item.data(), model, current));
            }).toList();
        }

        /** The last exchanged model with the content. A model whose dependencies agree with the context is better. */
        private Register.Entry entry(Map<Link, List<Register.Entry>> entries, WorkingData data, Map<Node, WorkingData> current) {
            var known = entries.getOrDefault(new Link(data.part().model(), data.revision()), List.of());
            if (known.size() > 1) {
                return known.stream().filter(entry -> dependencies.models(entry.values(form -> form.dependency)).values().stream().allMatch(other -> {
                    var used = current.get(Dependencies.link(other).graph());
                    return used == null || used.revision().equals(other.revision());
                })).findFirst().orElse(known.getFirst());
            }
            // The import possibly stopped after the commit. The commit contains the received header.
            return !known.isEmpty() ? known.getFirst() : data.imported() == null ? null : data.receivedHeader().map(header -> {
                var entry = Register.Entry.of(NodeFactory.createURI(data.imported()), data.part(), data.revision(), Instant.now(), ExchangeLog.Type.IMPORT, header);
                register.add(dataset, List.of(entry));
                return entry;
            }).orElse(null);
        }
    }
}
