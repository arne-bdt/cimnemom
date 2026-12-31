package io.github.arnebdt.cimnemom.nmm.move;

import io.github.arnebdt.cimnemom.nmm.access.DatasetType;
import io.github.arnebdt.cimnemom.nmm.access.DatasetTypes;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.cache.SchemaCache;
import io.github.arnebdt.cimnemom.nmm.cache.WorkingDataCache;
import io.github.arnebdt.cimnemom.nmm.change.ModelChanges;
import io.github.arnebdt.cimnemom.nmm.config.MoveLimits;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.context.Context;
import io.github.arnebdt.cimnemom.nmm.context.ContextRequest;
import io.github.arnebdt.cimnemom.nmm.context.Contexts;
import io.github.arnebdt.cimnemom.nmm.context.Roles;
import io.github.arnebdt.cimnemom.nmm.model.ExternalNames;
import io.github.arnebdt.cimnemom.nmm.model.ModelHeaders;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.Schemas;
import io.github.arnebdt.cimnemom.nmm.model.SuppliedProfile;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.move.MovePreview.Item;
import io.github.arnebdt.cimnemom.nmm.move.MovePreview.NotMoved;
import io.github.arnebdt.cimnemom.nmm.move.MovePreview.Problem;
import io.github.arnebdt.cimnemom.nmm.move.MovePreview.ProblemKind;
import io.github.arnebdt.cimnemom.nmm.move.MovePreview.ProjectName;
import io.github.arnebdt.cimnemom.nmm.move.MovePreview.Question;
import io.github.arnebdt.cimnemom.nmm.move.MovePreview.Subject;
import io.github.arnebdt.cimnemom.nmm.move.MoveRequest.Place;
import io.github.arnebdt.cimnemom.nmm.project.Project;
import io.github.arnebdt.cimnemom.nmm.project.Projects;
import io.github.arnebdt.cimnemom.nmm.store.CommitOptions;
import io.github.arnebdt.cimnemom.nmm.store.ObjectReader;
import io.github.arnebdt.cimnemom.nmm.store.RemoteState;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.store.Version;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.Uuid7;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.web.Access;
import io.github.arnebdt.cimnemom.web.Access.Operation;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.vocabulary.DCTerms;
import org.springframework.stereotype.Component;

/** Moves objects with their parts to a different authority, to a boundary or to the common data. */
// [impl->dsn~move-interface~5]
@Component
public class Moves {

    /** The end of the name of a profile that is only for boundaries, for example EQBD. */
    private static final String ONLY_BOUNDARY = "BD";

    /**
     * A possible target.
     *
     * @param profiles the profiles of its data that the user can read
     * @param creating the profiles for which the user can make new objects
     */
    public record Target(Place place, List<String> profiles, List<String> creating) {
    }

    /** The complete result of the calculation. */
    private record Calculated(MovePreview preview, MoveChanges changes, List<String> open) {
    }

    private final StoreClient store;
    private final Users users;
    private final DatasetTypes types;
    private final WorkingDataCache workingData;
    private final SchemaCache schemas;
    private final Contexts contexts;
    private final Roles roles;
    private final ModelChanges changes;
    private final Projects projects;
    private final MoveLimits limits;
    private final List<BorderTemplate.Source> templates;

    Moves(StoreClient store, Users users, WorkingDataCache workingData, SchemaCache schemas, Contexts contexts, Roles roles, ModelChanges changes, Projects projects, NmmSettings settings,
          DatasetTypes types) {
        this.types = types;
        this.store = store;
        this.users = users;
        this.workingData = workingData;
        this.schemas = schemas;
        this.contexts = contexts;
        this.roles = roles;
        this.changes = changes;
        this.projects = projects;
        this.limits = settings.moves();
        this.templates = BorderTemplate.read(limits.templatesDirectory());
    }

    /** The authorities, the boundaries and the common data that the user can read. */
    public List<Target> targets(String dataset, UUID commit) {
        var state = new RemoteState(store, dataset, commit);
        requireNoStudy(dataset);
        var access = users.forPreview(dataset);
        var places = new TreeMap<String, List<WorkingData>>();
        inputs(state, schemas.of(state).schemas()).values().stream().filter(data -> data.authority() != null && access.canRead(data.part().model()))
                .forEach(data -> places.computeIfAbsent(data.part().kind().ordinal() + " " + data.part().owner(), key -> new ArrayList<>()).add(data));
        return places.values().stream().map(all -> new Target(Place.of(all.getFirst().part().kind(), all.getFirst().authority()), profiles(all.stream()),
                profiles(all.stream().filter(data -> access.operations(data.part().model().toString()).contains(Operation.CREATE))))).toList();
    }

    private static List<String> profiles(Stream<WorkingData> data) {
        return data.map(item -> item.part().profile()).distinct().sorted().toList();
    }

    private void requireNoStudy(String dataset) {
        if (types.of(dataset) == DatasetType.STUDY) {
            throw new VersionException(Code.INVALID, "A move is possible only in the master data, and not in a study.");
        }
    }

    /** All inputs. Data of an independent profile, for example the names of time series, does not move. */
    private Map<Node, WorkingData> inputs(RemoteState state, Schemas profiles) {
        var result = new LinkedHashMap<Node, WorkingData>();
        workingData.of(state.dataset(), state.commit()).forEach((graph, data) -> {
            if (!profiles.isIndependent(data.part().profile()) && !roles.isResult(state.dataset(), state.commit(), data)) {
                result.put(graph, data);
            }
        });
        return result;
    }

    /** Calculate what a move would do. This changes nothing. */
    public MovePreview preview(String dataset, ContextRequest context, MoveRequest request) {
        return calculate(dataset, store.resolve(dataset, context.selector()), context, request).preview();
    }

    /**
     * The links between some objects and the objects of a place that the data cannot use.
     *
     * @param objects the objects, for example the ones of a move
     */
    // [impl->dsn~move-open-links~1]
    public CrossingLinks.Found links(String dataset, ContextRequest context, Set<Node> objects) {
        requireOnlyTime(context);
        Inputs.requireSize(objects.size(), limits.maxObjects());
        var commit = store.resolve(dataset, context.selector());
        var state = new RemoteState(store, dataset, commit);
        var access = users.forPreview(dataset);
        var profiles = schemas.of(state).schemas();
        var inputs = inputs(state, profiles);
        var request = new ContextRequest(new Selector(null, commit, null, null), List.of(), context.scenarioTime(), null, null, List.of());
        var found = contexts.resolve(dataset, contexts.atNewestTime(dataset, request, commit, access), commit, access);
        var data = found.chosen().stream().map(Context.Chosen::data).filter(item -> inputs.containsKey(item.part().model())).toList();
        var ownership = ownership(profiles);
        var budget = new Budget(new ObjectReader(store, dataset, commit), limits.maxStatements());
        return new CrossingLinks(budget, ownership, data, list -> inputs(budget, ownership, profiles, list)).find(commit, objects, limits.maxUsers(), found.isLimited());
    }

    private static void requireOnlyTime(ContextRequest context) {
        if (context.start() != null || context.version() != null || !context.models().isEmpty() || !context.authorities().isEmpty()) {
            throw MoveRequest.invalid("A move operates with the newest data of its two places. Do not use the parameters mas, start, version and model.");
        }
    }

    /** Move the objects in one commit. The client must give the commit of the preview, thus the user knows what happens. */
    // [impl->dsn~move-commit~3]
    public ModelChanges.Result move(String dataset, Version version, ContextRequest context, MoveRequest request) {
        var branch = version.branch();
        var head = store.head(dataset, branch);
        if (version.expected() == null) {
            throw MoveRequest.invalid("A move needs the header If-Match with the commit of its preview.");
        }
        if (!head.equals(version.expected())) {
            throw new VersionException(Code.PRECONDITION_FAILED, "The data changed after the preview. Read the preview again.");
        }
        var calculated = calculate(dataset, head, context, request);
        var preview = calculated.preview();
        if (!preview.problems().isEmpty()) {
            boolean isForbidden = preview.problems().stream().anyMatch(problem -> problem.kind() == ProblemKind.RIGHTS || problem.kind() == ProblemKind.HIDDEN);
            throw new VersionException(isForbidden ? Code.FORBIDDEN : Code.MODEL_CONFLICT, preview.problems().stream().map(Problem::text).distinct().limit(5).collect(Collectors.joining(" ")));
        }
        if (!calculated.open().isEmpty()) {
            throw new VersionException(Code.MODEL_CONFLICT, "These questions have no answer: " + calculated.open().stream().limit(5).collect(Collectors.joining("; ")) + ".");
        }
        var result = calculated.changes().changes();
        var id = Uuid7.create(Instant.now());
        ModelHeaders.update(new RemoteState(store, dataset, head), result, id, Set.of());
        int number = preview.objects().size();
        return changes.commit(dataset, branch, head, version.info("Move " + number + (number == 1 ? " object" : " objects") + " from " + request.from().mas() + " to " + request.to().mas()),
                result, CommitOptions.NONE.withId(id));
    }

    private Calculated calculate(String dataset, UUID commit, ContextRequest context, MoveRequest request) {
        requireOnlyTime(context);
        var state = new RemoteState(store, dataset, commit);
        requireNoStudy(dataset);
        var access = users.forPreview(dataset);
        var profiles = schemas.of(state).schemas();
        var inputs = inputs(state, profiles);
        for (var place : List.of(request.from(), request.to())) {
            if (inputs.values().stream().noneMatch(data -> place.contains(data.part()) && access.canRead(data.part().model()))) {
                throw new VersionException(Code.NOT_FOUND, "The dataset contains no data of the kind " + place.kind() + " for " + place.mas() + ".");
            }
        }
        var ownership = ownership(profiles);
        var start = context.scenarioTime() != null ? context.scenarioTime() : newestTime(dataset, commit, request, access);
        var offer = BorderOffer.of(request, inputs.values(), inputs.keySet().stream().filter(access::canRead).collect(Collectors.toSet()), templates(profiles), ownership, profiles,
                new Budget(new ObjectReader(store, dataset, commit), limits.maxStatements()), data -> profilesOf(data, profiles));
        // A changed boundary can apply to more times. The move then also needs these times.
        var borders = new HashSet<Place>();
        while (true) {
            var calculated = calculate(state, inputs, request, start, access, profiles, ownership, offer, borders);
            if (!borders.addAll(calculated.changes().plan().changedBoundaries())) {
                return calculated;
            }
        }
    }

    private Ownership ownership(Schemas profiles) {
        return new Ownership(profiles, limits.owners(), templates(profiles).stream().map(BorderTemplate::link).collect(Collectors.toSet()));
    }

    /** The templates for the version of CIM in the dataset. */
    private List<BorderTemplate> templates(Schemas profiles) {
        var namespaces = SuppliedProfile.namespaces(profiles, "");
        return namespaces.stream().flatMap(cim -> templates.stream().map(template -> BorderTemplate.of(template, cim))).toList();
    }

    private Calculated calculate(RemoteState state, Map<Node, WorkingData> inputs, MoveRequest request, Instant start, Access access, Schemas profiles, Ownership ownership, BorderOffer offer,
                                 Set<Place> borders) {
        var dataset = state.dataset();
        var commit = state.commit();
        var selector = new Selector(null, commit, null, null);
        var scope = Scope.of(request, inputs, workingData.slots(dataset, commit), start, borders,
                time -> contexts.resolve(dataset, new ContextRequest(selector, List.of(), time, null, null, List.of()), commit));
        var budget = new Budget(new ObjectReader(store, dataset, commit), limits.maxStatements());
        var source = scope.pairs().keySet().stream().collect(Collectors.partitioningBy(data -> access.canRead(data.part().model())));
        var target = scope.targets().stream().filter(data -> access.canRead(data.part().model())).toList();
        var others = scope.others().values().stream().collect(Collectors.partitioningBy(data -> access.canRead(data.part().model())));
        var graphs = new TreeMap<String, Set<Node>>();
        scope.pairs().forEach((from, parts) -> parts.forEach(part -> graphs.computeIfAbsent(from.part().profile(), profile -> new HashSet<>()).add(part.model())));
        var data = new MovePlan.Data(budget, ownership, inputs(budget, ownership, profiles, source.get(true)), inputs(budget, ownership, profiles, target),
                inputs(budget, ownership, profiles, others.get(true)), Scope.graphs(source.get(false)), Scope.graphs(others.get(false)), graphs, commit, item -> permitted(item.part(), profiles, () -> profilesOf(item, profiles)));
        // An object in two grids needs two identifiers. A boundary and a grid can contain the same container.
        var plan = new MovePlan(request, data, limits, offer, node -> request.to().isGrid() ? BorderChanges.newObject(commit, node, request.to().owner()) : node);
        var result = new MoveChanges(request, plan, scope, data, access);
        removeLinks(state, scope, result);
        examineSchemas(request, plan, scope, data, profiles);
        var open = plan.questions().open();
        return new Calculated(preview(state, request, scope, plan, result, data, access, open), result, open);
    }

    /** Without a scenario time, the newest one of the two places applies. */
    private Instant newestTime(String dataset, UUID commit, MoveRequest request, Access access) {
        return Stream.of(request.from(), request.to()).filter(Place::isGrid).flatMap(place -> authorities(dataset, commit, place).stream())
                .flatMap(authority -> contexts.scenarioTimes(dataset, commit, authority, access).stream()).max(Comparator.naturalOrder())
                .orElseGet(() -> contexts.atNewestTime(dataset, new ContextRequest(new Selector(null, commit, null, null), List.of(), null, null, null, List.of()), commit, access).scenarioTime());
    }

    /** The authority as the headers write it. The client can use a different form with the same meaning. */
    private Set<String> authorities(String dataset, UUID commit, Place place) {
        return workingData.of(dataset, commit).values().stream().filter(data -> place.contains(data.part())).map(WorkingData::authority).filter(Objects::nonNull).collect(Collectors.toSet());
    }

    private static Inputs inputs(Budget budget, Ownership ownership, Schemas schemas, List<WorkingData> data) {
        var names = new LinkedHashMap<String, Set<String>>();
        data.forEach(item -> names.computeIfAbsent(item.part().profile(), profile -> new HashSet<>()).addAll(profilesOf(item, schemas)));
        return new Inputs(budget, ownership, data, names);
    }

    /** The IRIs of the profiles in a header. */
    private static Set<String> profileIris(WorkingData data) {
        return Stream.of(ModelHeaders.PROFILE, DCTerms.conformsTo.asNode()).flatMap(property -> WorkingData.values(data.info(), data.part().model(), property).stream())
                .filter(iri -> !iri.endsWith("#")).collect(Collectors.toCollection(TreeSet::new));
    }

    /** The short names. One model can have more than one profile, for example EQ, OP and SC. */
    private static Set<String> profilesOf(WorkingData data, Schemas schemas) {
        var result = profileIris(data).stream().flatMap(iri -> schemas.find(iri).stream()).collect(Collectors.toCollection(TreeSet::new));
        result.add(data.part().profile());
        return result;
    }

    // [impl->dsn~move-schemas~3]
    private static void examineSchemas(MoveRequest request, MovePlan plan, Scope scope, MovePlan.Data data, Schemas schemas) {
        for (var pair : scope.pairs().entrySet()) {
            var from = pair.getKey();
            var profile = from.part().profile();
            var objects = Stream.concat(plan.objects().stream(), plan.copies().keySet().stream()).filter(node -> plan.moves(node, profile)).map(node -> data.source().statements(node).get(profile)).filter(Objects::nonNull).toList();
            if (objects.isEmpty()) {
                continue;
            }
            for (var to : pair.getValue().stream().map(part -> scope.inputs().get(part.model())).filter(Objects::nonNull).toList()) {
                if (request.from().isGrid() && request.to().isGrid()) {
                    var missing = profileIris(from);
                    missing.removeAll(profileIris(to));
                    if (!missing.isEmpty()) {
                        plan.problems().add(new Problem(ProblemKind.SCHEMA, "The data " + to.part().model() + " does not have the same profiles as the source. These profiles are absent: "
                                + String.join(", ", missing) + ".", to.part().model().toString(), null, List.copyOf(missing)));
                    }
                    continue;
                }
                // The header of a boundary often names only a vocabulary. Thus the service compares the objects with the profile, and not the headers.
                var permitted = permitted(to.part(), schemas, () -> profilesOf(to, schemas));
                var absent = objects.stream().flatMap(List::stream).map(t -> name(t, permitted, data.ownership())).filter(Objects::nonNull).distinct().sorted().toList();
                if (!absent.isEmpty()) {
                    plan.problems().add(new Problem(ProblemKind.PROFILE, "The profile " + String.join(", ", permitted) + " of the target does not contain " + String.join(", ", absent) + ".",
                            to.part().model().toString(), null, absent));
                }
            }
        }
    }

    /** The profiles whose classes some data can contain. A boundary has an own profile, for example EQBD. */
    static Set<String> permitted(Part part, Schemas schemas, Supplier<Set<String>> own) {
        return part.kind() == Part.Kind.BOUNDARY && schemas.contains(part.profile() + ONLY_BOUNDARY) ? Set.of(part.profile() + ONLY_BOUNDARY) : own.get();
    }

    /** The class or the property of a statement if the profiles do not permit it, or null. */
    static String name(Triple t, Set<String> profiles, Ownership ownership) {
        boolean isType = t.getPredicate().equals(Inputs.TYPE);
        boolean isPermitted = isType ? ownership.role(profiles, t.getObject()) == Ownership.Role.CREATES : ownership.contains(profiles, t.getPredicate());
        return isPermitted ? null : (isType ? t.getObject() : t.getPredicate()).toString();
    }

    private MovePreview preview(RemoteState state, MoveRequest request, Scope scope, MovePlan plan, MoveChanges result, MovePlan.Data data, Access access, List<String> open) {
        var source = data.source();
        var objects = plan.objects().stream().map(node -> new Item(node.toString(), MovePlan.text(source.type(node)), source.name(node), source.homes(node))).toList();
        var earlier = scope.inputs().values().stream().filter(item -> request.from().contains(item.part()) && request.from().isGrid() && access.canRead(item.part().model()))
                .map(WorkingData::start).filter(time -> time != null && !scope.times().contains(time)).distinct().sorted().toList();
        var openLinks = plan.openLinks();
        // An object that goes away has no open links.
        var remaining = openLinks.links().stream().filter(link -> !result.borders().gone().contains(link.object())).toList();
        var links = Stream.concat(remaining.stream(), result.borders().links().stream()).distinct().toList();
        // The service then also deletes the information about this data. Thus nobody can move objects to this place later, only an undo brings them back.
        var emptied = Stream.concat(scope.pairs().keySet().stream(), scope.inputs().values().stream().filter(item -> item.part().kind() == Part.Kind.BOUNDARY && !request.from().contains(item.part())))
                .map(item -> item.part().model()).filter(access::canRead).filter(graph -> isEmpty(state, result, graph)).map(Node::toString).sorted().toList();
        var problems = plan.problems().stream().distinct().map(problem -> new Problem(problem.kind(), users.withReason(problem.text()), problem.graph(), problem.operations(), problem.names())).toList();
        var names = plan.objects().stream().map(Node::toString).collect(Collectors.toSet());
        var changing = projects.changing(state.dataset(), names).stream().map(project -> new ProjectName(project.id(), project.title())).toList();
        return new MovePreview(state.commit(), problems.isEmpty() && open.isEmpty(), plan.isLimited(), request.from(), request.to(), List.copyOf(scope.times()), earlier, objects,
                result.amounts(), problems, questions(plan, data, open), links, openLinks.count() + links.size() - openLinks.links().size(), plan.broken(), plan.alsoIn(), emptied, notMoved(state, request, plan, data, access),
                results(state, request, scope, access), changing,
                plan.offer().boundaries().stream().map(item -> new MovePreview.Boundary(item.mas(), item.equals(plan.offer().usual()), item.template().title(), item.template().options())).toList(),
                result.borders().points(), plan.copies().entrySet().stream().map(item -> new MovePreview.Copy(source.item(item.getKey()), item.getValue().toString())).toList());
    }

    /** A boundary without its last point does not exist any more. Thus the two authorities do not need it. */
    // [impl->dsn~move-internal-border~2]
    private static void removeLinks(RemoteState state, Scope scope, MoveChanges result) {
        var versions = result.plan().changedBoundaries().stream().map(place -> scope.inputs().values().stream().map(WorkingData::part).filter(place::contains).map(Part::model).toList());
        var emptied = versions.filter(graphs -> graphs.stream().allMatch(graph -> isEmpty(state, result, graph))).flatMap(List::stream).collect(Collectors.toSet());
        if (!emptied.isEmpty()) {
            Stream.concat(scope.pairs().keySet().stream(), scope.targets().stream()).distinct().forEach(user -> user.links().stream().filter(link -> emptied.contains(link.graph()))
                    .forEach(link -> result.changes().in(user.part().info()).delete(Triple.create(user.part().model(), WorkingData.USES, link.node()))));
        }
    }

    private static boolean isEmpty(RemoteState state, MoveChanges result, Node graph) {
        var change = result.changes().graphs().get(graph);
        return change != null && state.size(graph) + change.additions().size() - change.deletions().size() == 0;
    }

    private static List<Question> questions(MovePlan plan, MovePlan.Data data, List<String> open) {
        var questions = plan.questions();
        var moved = plan.moved();
        data.load(questions.groups().values().stream().flatMap(group -> group.entries().values().stream()).filter(entry -> entry.source != null)
                .flatMap(entry -> Stream.concat(entry.source.stream(), entry.target.stream())).filter(Node::isURI).collect(Collectors.toSet()));
        return questions.groups().entrySet().stream().map(item -> {
            var key = item.getKey();
            var group = item.getValue();
            boolean isShared = key.kind() == MovePreview.QuestionKind.SHARED;
            var range = key.kind() == MovePreview.QuestionKind.TO_STAYING ? data.ownership().range(key.property()) : null;
            return new Question(key.id(), key.kind(), key.profile(), MovePlan.text(key.type()), MovePlan.text(key.property()), group.choices(), group.usual(), !open.contains(key.id()),
                    MovePlan.text(range), group.entries().size() + group.more, group.entries().values().stream().map(entry -> {
                        var object = key.kind() == MovePreview.QuestionKind.OLD_BORDER ? data.item(entry.object) : data.source().item(entry.object);
                        var border = questions.border(key, entry);
                        return new Subject(object.object(), object.type(), object.name(), entry.count(), moved.get(entry), questions.shown(key, entry), questions.replacement(key, entry), entry.joined,
                                entry.proposals, entry.isInside, entry.border, values(entry.source, data), values(entry.target, data), isShared ? places(entry) : null,
                                entry.ends, border == null ? null : border.boundary().mas(), border == null ? null : border.option(), entry.removes, entry.notes == null || entry.notes.isEmpty() ? null : entry.notes);
                    }).toList());
        }).toList();
    }

    /** The newest data of each third place that also contains the object. */
    private static List<String> places(Questions.Entry entry) {
        return List.copyOf(entry.links.stream().map(Triple::getObject).collect(Collectors.toMap(graph -> Part.of(graph).orElseThrow().series(), Node::toString,
                (one, other) -> one.compareTo(other) > 0 ? one : other, TreeMap::new)).values());
    }

    private static List<MovePreview.Value> values(List<Node> values, MovePlan.Data data) {
        return values == null ? null : values.stream().map(value -> {
            if (!value.isURI()) {
                return new MovePreview.Value(value.isLiteral() ? value.getLiteralLexicalForm() : "(more than one value)", null, null);
            }
            var item = data.item(value);
            return new MovePreview.Value(item.object(), item.type(), item.name());
        }).toList();
    }

    /** The other data of the source that names the moved objects: the names of other systems, and data of independent profiles. */
    // [impl->dsn~move-effects~2]
    private List<NotMoved> notMoved(RemoteState state, MoveRequest request, MovePlan plan, MovePlan.Data data, Access access) {
        if (!request.from().isGrid()) {
            return List.of();
        }
        var all = workingData.of(state.dataset(), state.commit());
        var profiles = schemas.of(state).schemas();
        var graphs = new ArrayList<Node>(all.values().stream().map(WorkingData::part).filter(part -> request.from().contains(part) && profiles.isIndependent(part.profile())).map(Part::model).toList());
        state.graphNames().stream().filter(graph -> graph.toString().startsWith(ExternalNames.START) && graph.toString().endsWith(":" + request.from().owner())).forEach(graphs::add);
        return graphs.stream().filter(access::canRead).map(graph -> {
            var found = new HashSet<Node>();
            data.budget().construct(plan.objects(), List.of(graph), "?o ?p ?o", "VALUES ?o { %s } ?s ?p ?o").forEach(t -> found.add(t.getSubject()));
            data.budget().construct(plan.objects(), List.of(graph), "?s ?p ?s", "VALUES ?s { %s } ?s ?p ?o").forEach(t -> found.add(t.getSubject()));
            return new NotMoved(graph.toString(), found.size());
        }).filter(item -> item.objects() > 0).toList();
    }

    /** The results that use the changed inputs. A new calculation must replace them. */
    // [impl->dsn~move-effects~2]
    private List<String> results(RemoteState state, MoveRequest request, Scope scope, Access access) {
        return workingData.of(state.dataset(), state.commit()).values().stream().filter(item -> !scope.inputs().containsKey(item.part().model())
                && (item.start() == null || scope.times().isEmpty() || scope.times().contains(item.start()))
                && (request.from().contains(item.part()) || request.to().contains(item.part())) && access.canRead(item.part().model())
                && roles.isResult(state.dataset(), state.commit(), item)).map(item -> item.part().model().toString()).sorted().toList();
    }
}
