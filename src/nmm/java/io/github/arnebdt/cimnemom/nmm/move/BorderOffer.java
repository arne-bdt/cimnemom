package io.github.arnebdt.cimnemom.nmm.move;

import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.Schemas;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.move.MoveRequest.Answer;
import io.github.arnebdt.cimnemom.nmm.move.MoveRequest.Place;
import io.github.arnebdt.cimnemom.nmm.store.ObjectReader;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.ArrayList;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;

/**
 * The boundaries that can get a new boundary point.
 *
 * @param boundaries the boundaries that the user can read and that have a suitable template
 * @param usual      the only one between the two authorities, or null
 * @param hidden     the short names of the authorities of the boundaries that the user cannot read
 * @param taken      the short names of all authorities of grids and of common data
 */
// [impl->dsn~move-border-templates~2]
record BorderOffer(List<Boundary> boundaries, Boundary usual, Set<String> hidden, Set<String> taken) {

    static final BorderOffer NOTHING = new BorderOffer(List.of(), null, Set.of(), Set.of());
    private static final Pattern ADDRESS = Pattern.compile("(?i)[a-z][a-z\\d+.-]*:[^\\s<>\"{}|\\\\^`]+");

    /**
     * @param versions the data of this boundary. A new boundary has none.
     * @param patterns the data whose headers a new boundary gets, one for each profile. The list is empty for a boundary that is already there.
     */
    record Boundary(String mas, List<WorkingData> versions, BorderTemplate template, List<WorkingData> patterns) {

        boolean isNew() {
            return !patterns.isEmpty();
        }

        Place place() {
            return Place.of(Part.Kind.BOUNDARY, mas);
        }

        /** The names of its graphs for all times. */
        Set<Node> graphs() {
            return isNew() ? patterns.stream().map(pattern -> created(pattern).model()).collect(Collectors.toSet()) : Scope.graphs(versions);
        }

        /** The data that the service makes for a new boundary from one of its patterns. */
        Part created(WorkingData pattern) {
            return new Part(Part.Kind.BOUNDARY, pattern.part().profile(), Part.owner(mas), pattern.part().time());
        }
    }

    /** What the user decides about a new boundary point. */
    record Decision(Boundary boundary, String option) {
    }

    /**
     * Find a template for each boundary. The best one is a template whose classes the boundary already uses. Otherwise, its profile must describe them.
     *
     * @param profiles finds the profiles in the header of some data
     */
    static BorderOffer of(MoveRequest request, Collection<WorkingData> inputs, Set<Node> readable, List<BorderTemplate> templates, Ownership ownership, Schemas schemas, Budget budget,
                          Function<WorkingData, Set<String>> profiles) {
        if (!request.from().isGrid() || !request.to().isGrid() || templates.isEmpty()) {
            return NOTHING;
        }
        var all = inputs.stream().filter(data -> data.part().kind() == Part.Kind.BOUNDARY && data.authority() != null).collect(Collectors.partitioningBy(data -> readable.contains(data.part().model())));
        var used = used(all.get(true), templates, budget);
        var owners = new TreeMap<String, List<WorkingData>>();
        all.get(true).forEach(data -> owners.computeIfAbsent(data.part().owner(), owner -> new ArrayList<>()).add(data));
        var found = owners.values().stream().map(versions -> {
            var own = versions.stream().flatMap(data -> used.getOrDefault(data.part().model(), Set.of()).stream()).collect(Collectors.toSet());
            return templates.stream().filter(template -> own.containsAll(template.needs())).findFirst().or(() -> templates.stream().filter(template -> versions.stream()
                    .filter(data -> template.profiles("boundary").contains(profile(data.part()))).anyMatch(data -> describes(template, data, ownership, schemas, profiles))).findFirst())
                    .map(template -> new Boundary(versions.getFirst().authority(), versions.stream().filter(data -> template.profiles("boundary").contains(profile(data.part()))).toList(), template, List.of()))
                    .filter(boundary -> !boundary.versions().isEmpty()).orElse(null);
        }).filter(Objects::nonNull).toList();
        var both = List.of(request.from(), request.to()).stream().map(place -> inputs.stream().filter(data -> place.contains(data.part())).flatMap(data -> data.links().stream())
                .filter(link -> link.part().kind() == Part.Kind.BOUNDARY).map(link -> link.part().owner()).collect(Collectors.toSet())).toList();
        var common = found.stream().filter(boundary -> both.stream().allMatch(names -> names.contains(boundary.place().owner()))).toList();
        if (common.size() > 1) {
            // A grid can also use the boundary between the other one and a third grid. Only the correct boundary has nodes with equipment of both.
            common = common.stream().filter(boundary -> isBetween(boundary, request, inputs, readable, budget)).toList();
        }
        return new BorderOffer(found, common.size() == 1 ? common.getFirst() : null, all.get(false).stream().map(data -> data.part().owner()).collect(Collectors.toSet()),
                inputs.stream().map(WorkingData::part).filter(part -> part.kind() != Part.Kind.BOUNDARY).map(Part::owner).collect(Collectors.toSet()));
    }

    /** The profile in a template. In CGMES 2.4.15, the keyword of a boundary is for example EQ_BD, and the service keeps the character "_". */
    static String profile(Part part) {
        return part.kind() == Part.Kind.BOUNDARY && part.profile().endsWith("_") ? part.profile().substring(0, part.profile().length() - 1) : part.profile();
    }

    /** Test if the two authorities have equipment at the same node of a boundary. */
    private static boolean isBetween(Boundary boundary, MoveRequest request, Collection<WorkingData> inputs, Set<Node> readable, Budget budget) {
        return !shared(boundary, request, inputs, readable::contains, budget, " LIMIT 1").isEmpty();
    }

    /** The nodes of a boundary where the two authorities have equipment before the move. A boundary can also contain the nodes of other borders. */
    static Set<Node> shared(Boundary boundary, MoveRequest request, Collection<WorkingData> inputs, Predicate<Node> readable, Budget budget) {
        return boundary.isNew() ? Set.of() : shared(boundary, request, inputs, readable, budget, "");
    }

    private static Set<Node> shared(Boundary boundary, MoveRequest request, Collection<WorkingData> inputs, Predicate<Node> readable, Budget budget, String limit) {
        var graphs = List.of(request.from(), request.to()).stream().map(place -> ObjectReader.values(inputs.stream().map(WorkingData::part).filter(part -> place.contains(part)
                && boundary.versions().stream().anyMatch(data -> profile(data.part()).equals(part.profile()))).map(Part::model).filter(readable).filter(ObjectReader::isSafe).toList())).toList();
        var link = "<" + boundary.template().link().getURI() + ">";
        return budget.construct("CONSTRUCT { ?n a ?n } { SELECT DISTINCT ?n { VALUES ?b { " + ObjectReader.values(boundary.graphs()) + " } GRAPH ?b { ?n a ?type } VALUES ?f { " + graphs.getFirst()
                + " } GRAPH ?f { ?x " + link + " ?n } VALUES ?t { " + graphs.getLast() + " } GRAPH ?t { ?y " + link + " ?n } }" + limit + " }").stream().map(Triple::getSubject).collect(Collectors.toSet());
    }

    private static boolean describes(BorderTemplate template, WorkingData data, Ownership ownership, Schemas schemas, Function<WorkingData, Set<String>> profiles) {
        var names = Moves.permitted(data.part(), schemas, () -> profiles.apply(data));
        return template.needs().stream().allMatch(name -> ownership.contains(names, name) || ownership.role(names, name) == Ownership.Role.CREATES);
    }

    /** The names from the templates that each boundary already contains. */
    private static Map<Node, Set<Node>> used(List<WorkingData> data, List<BorderTemplate> templates, Budget budget) {
        var result = new HashMap<Node, Set<Node>>();
        var needs = templates.stream().flatMap(template -> template.needs().stream()).collect(Collectors.toSet());
        var graphs = data.stream().map(item -> item.part().model()).filter(ObjectReader::isSafe).toList();
        if (!needs.isEmpty() && !graphs.isEmpty()) {
            budget.construct("CONSTRUCT { ?g a ?n } { SELECT DISTINCT ?g ?n { VALUES ?g { " + ObjectReader.values(graphs) + " } VALUES ?n { " + ObjectReader.values(needs)
                    + " } GRAPH ?g { { ?s a ?n } UNION { ?s ?n ?o } } } }").forEach(t -> result.computeIfAbsent(t.getSubject(), graph -> new HashSet<>()).add(t.getObject()));
        }
        return result;
    }

    /** Test if a template operates with this property, for example the one from a terminal to its node. */
    boolean isLink(Node property) {
        return property != null && links().contains(property);
    }

    Set<Node> links() {
        return boundaries.stream().map(boundary -> boundary.template().link()).collect(Collectors.toSet());
    }

    /** The classes that the templates read from the complete grid. */
    Set<Node> central() {
        return boundaries.stream().flatMap(boundary -> boundary.template().reads().stream()).collect(Collectors.toSet());
    }

    boolean isBusbar(Node type) {
        return type != null && boundaries.stream().anyMatch(boundary -> boundary.template().busbars().contains(type));
    }

    /** The boundary with this data. */
    Optional<Boundary> with(Node graph) {
        return boundaries.stream().filter(boundary -> boundary.graphs().contains(graph)).findFirst();
    }

    /** @return the decision, or null if the answer names no boundary and there is no usual one */
    Decision decide(Answer answer) {
        var boundary = answer.boundary() == null ? usual : find(answer.boundary());
        if (boundary == null) {
            return null;
        }
        var option = answer.option() == null ? boundary.template().options().getFirst().id() : answer.option();
        if (!boundary.template().hasOption(option)) {
            throw MoveRequest.invalid("The template " + boundary.template().title() + " has no option " + option + ".");
        }
        return new Decision(boundary, option);
    }

    /** A name that no boundary has makes a new one. It gets the profile and the time of a boundary that is already there. */
    private Boundary find(String mas) {
        var owner = Part.owner(mas);
        if (hidden.contains(owner)) {
            throw MoveRequest.invalid("You cannot use the boundary " + mas + ".");
        }
        return boundaries.stream().filter(boundary -> boundary.place().owner().equals(owner)).findFirst().orElseGet(() -> {
            // The name goes into the headers of the files. Without this test, an error of the user becomes a boundary that nobody wants.
            if (!ADDRESS.matcher(mas).matches()) {
                throw MoveRequest.invalid("The name of a new boundary must be a complete address without spaces, for example https://example.org/north-south. This is not one: " + mas);
            }
            if (taken.contains(owner)) {
                throw MoveRequest.invalid("A grid or the common data already has the name " + mas + ". Use a different name for the new boundary.");
            }
            var pattern = usual != null ? usual : boundaries.getFirst();
            // One pattern for each profile. In CGMES 2.4.15, a boundary has two files.
            var patterns = pattern.versions().stream().collect(Collectors.toMap(data -> data.part().profile(), Function.identity(), (one, other) -> one, TreeMap::new)).values();
            return new Boundary(mas, List.of(), pattern.template(), List.copyOf(patterns));
        });
    }
}
