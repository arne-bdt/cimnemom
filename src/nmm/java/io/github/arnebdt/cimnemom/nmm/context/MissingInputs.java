package io.github.arnebdt.cimnemom.nmm.context;

import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.cache.SchemaCache;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.context.Context.Chosen;
import io.github.arnebdt.cimnemom.nmm.model.Part.Kind;
import io.github.arnebdt.cimnemom.nmm.model.Study;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.register.Dependencies;
import io.github.arnebdt.cimnemom.nmm.store.ObjectReader;
import io.github.arnebdt.cimnemom.nmm.store.RemoteState;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import org.apache.jena.graph.Node;
import org.springframework.stereotype.Component;

/** Tells what a calculation in a study needs and does not find: profiles, models, and values for objects of the grid. */
// [impl->dsn~missing-inputs~3]
@Component
public class MissingInputs {

    /** An authority without data of a profile that each calculation reads. */
    public record MissingProfile(String mas, String profile) {
    }

    /** Data that somebody made for an older version of other data. A calculation is possible. */
    public record Outdated(String data, List<String> uses) {
    }

    /** Data from the master data that applies, because the study has no data of its own for this time. */
    // [impl->dsn~substitutes~1]
    public record Substitute(String data, String mas, String profile) {
    }

    /**
     * The objects of one class without values.
     *
     * @param type    the class
     * @param profile the profile that contains the values
     * @param count   the number of all these objects
     * @param objects not more objects than the setting permits
     */
    public record WithoutValues(String type, String profile, long count, List<String> objects) {
    }

    /**
     * @param isComplete true if nothing is missing. Outdated data and substitutes do not change it.
     * @param limited    true if the context has more data that the user cannot read
     */
    public record Report(UUID commit, Instant scenarioTime, boolean isComplete, List<MissingProfile> profiles, List<Context.MissingItem> models, List<Outdated> outdated,
                         List<Substitute> substitutes, List<WithoutValues> withoutValues, boolean limited) {
    }

    private final Contexts contexts;
    private final Users users;
    private final StoreClient store;
    private final SchemaCache schemas;
    private final NmmSettings settings;

    MissingInputs(Contexts contexts, Users users, StoreClient store, SchemaCache schemas, NmmSettings settings) {
        this.contexts = contexts;
        this.users = users;
        this.store = store;
        this.schemas = schemas;
        this.settings = settings;
    }

    /**
     * @param request the authorities and the time. Without a time, the first one of the period with data applies, or the start of the period.
     * @param study   the origin of the study, or null if the dataset is not a copy
     */
    public Report find(String dataset, ContextRequest request, UUID commit, Study study) {
        var time = request.scenarioTime();
        if (time == null && study != null) {
            time = contexts.inputTimes(dataset, commit, request.authorities(), study.start(), study.end()).stream().findFirst().orElse(study.start());
        }
        var context = contexts.resolve(dataset, new ContextRequest(request.selector(), request.authorities(), time, null, null, List.of()), commit, users.forReading(dataset));
        var grids = context.chosen().stream().filter(item -> item.data().part().kind() == Kind.GRID).toList();
        var inputs = settings.inputProfiles();

        // An authority without one of the profiles, for example with contingencies only, is not a grid for a calculation.
        var found = new TreeMap<String, TreeSet<String>>();
        grids.stream().map(Chosen::data).filter(data -> data.authority() != null && inputs.contains(data.part().profile()))
                .forEach(data -> found.computeIfAbsent(data.authority(), authority -> new TreeSet<>()).add(data.part().profile()));
        request.authorities().forEach(authority -> found.computeIfAbsent(authority, name -> new TreeSet<>()));
        var profiles = found.entrySet().stream().flatMap(item -> inputs.stream().filter(profile -> !item.getValue().contains(profile)).map(profile -> new MissingProfile(item.getKey(), profile))).toList();
        var models = context.missing().stream().map(item -> new Context.MissingItem(item.model(), item.user().part().model().getURI())).distinct().toList();
        var outdated = context.chosen().stream().filter(item -> item.links().isOutdated()).map(item -> new Outdated(item.data().part().model().getURI(),
                item.links().uses().stream().filter(Dependencies.Use::isOutdated).map(use -> use.graph().getURI()).toList())).toList();

        var substitutes = grids.stream().filter(Chosen::isSubstitute).map(Chosen::data).map(data -> new Substitute(data.part().model().getURI(), data.authority(), data.part().profile())).toList();

        var withoutValues = new ArrayList<WithoutValues>();
        var all = grids.isEmpty() ? null : schemas.of(new RemoteState(store, dataset, commit)).schemas();
        for (var profile : grids.isEmpty() ? List.<String>of() : inputs) {
            // Without the complete data of an authority, all of its objects have no values. Then the profile is the answer, and not thousands of objects.
            var others = grids.stream().filter(item -> !item.isResult() && !item.data().part().profile().equals(profile) && !profiles.contains(new MissingProfile(item.data().authority(), profile))).toList();
            var types = others.isEmpty() ? List.<Node>of() : DescribedClasses.withValues(all, profile);
            if (!types.isEmpty()) {
                withoutValues.addAll(withoutValues(dataset, context, others, grids.stream().filter(item -> item.data().part().profile().equals(profile)).toList(), profile, types));
            }
        }
        return new Report(commit, context.scenarioTime(), profiles.isEmpty() && models.isEmpty() && withoutValues.isEmpty(), profiles, models, outdated, substitutes, withoutValues, context.isLimited());
    }

    /** The store counts the objects, thus this service reads no complete graph. */
    private List<WithoutValues> withoutValues(String dataset, Context context, List<Chosen> others, List<Chosen> values, String profile, List<Node> types) {
        var absent = values.isEmpty() ? "" : " FILTER NOT EXISTS { VALUES ?v { " + files(values) + " } GRAPH ?v { ?o a ?any } }";
        var places = "VALUES ?g { " + files(others) + " } GRAPH ?g { ?o a ?t }" + absent;
        var counts = new LinkedHashMap<String, Long>();
        store.select(dataset, context.commit(), context.modelView(), "SELECT ?t (COUNT(DISTINCT ?o) AS ?n) { VALUES ?t { " + ObjectReader.values(types) + " } " + places + " } GROUP BY ?t ORDER BY ?t",
                row -> counts.put(row.get("t").getURI(), ((Number) row.get("n").getLiteralValue()).longValue()));
        if (counts.isEmpty()) {
            return List.of();
        }
        var objects = new LinkedHashMap<String, TreeSet<String>>();
        var parts = counts.keySet().stream().map(type -> "{ SELECT DISTINCT ?t ?o { VALUES ?t { <" + type + "> } " + places + " } LIMIT " + settings.objectsWithoutValues() + " }").collect(Collectors.joining(" UNION "));
        store.select(dataset, context.commit(), context.modelView(), "SELECT ?t ?o { " + parts + " }",
                row -> objects.computeIfAbsent(row.get("t").getURI(), type -> new TreeSet<>()).add(row.get("o").toString()));
        return counts.entrySet().stream().map(item -> new WithoutValues(item.getKey(), profile, item.getValue(), List.copyOf(Objects.requireNonNullElse(objects.get(item.getKey()), new TreeSet<>())))).toList();
    }

    private static String files(List<Chosen> items) {
        return ObjectReader.values(items.stream().map(Chosen::data).map(WorkingData::part).map(part -> part.file()).toList());
    }
}
