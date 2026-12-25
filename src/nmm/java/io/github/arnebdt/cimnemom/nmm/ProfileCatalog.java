package io.github.arnebdt.cimnemom.nmm;

import io.github.arnebdt.cimnemom.nmm.ProfileDescription.Resource;
import io.github.arnebdt.cimnemom.nmm.ProfileDescription.Role;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.vocabulary.OWL2;
import org.apache.jena.vocabulary.RDF;
import org.apache.jena.vocabulary.RDFS;

/**
 * Knows which shapes belong to which profile, and which data and schemas they need.
 *
 * <p>The descriptions of the profiles (DX-PROF) supply these facts. This class also finds them itself, from the names of the classes
 * and properties in the shapes. Thus it can make a missing description, and it finds errors in an existing one.
 */
// [impl->dsn~profile-analysis~1]
final class ProfileCatalog {

    static final String SHAPES = "cgmes:shapes:";
    private static final String HEADER = "FH";
    private static final List<String> HEADER_VOCABULARIES = List.of("http://iec.ch/TC57/61970-552/", "http://www.w3.org/ns/dcat#",
            "http://purl.org/dc/terms/", "http://www.w3.org/ns/prov#", "https://cim4.eu/ns/dcatcim");
    private static final int MAX_TERMS = 20;

    /** A profile that is necessary, and the names that are the cause. */
    record Need(String profile, String kind, List<String> terms) {
    }

    /** A problem in a description. The codes are the same as in the plan for OpenCGMES. */
    record Finding(String code, String severity, String text) {
    }

    /**
     * One set of shapes.
     *
     * @param graph    the graph with the shapes
     * @param iris     the values of owl:versionIRI
     * @param profiles the profiles that this set belongs to. If it is empty, the set belongs to all data together.
     * @param role     the role in the description, or the role that this class found
     * @param isListed true if a description contains the set
     * @param needs    the other profiles whose names the shapes use
     * @param header   true if the shapes examine the headers of models
     * @param unknown  the names that no schema contains
     */
    record ShapesSet(String graph, List<String> iris, List<String> profiles, Role role, boolean isListed, List<Need> needs, boolean header,
                     List<String> unknown) {

        String name() {
            return graph.substring(SHAPES.length());
        }
    }

    /**
     * One profile.
     *
     * @param isDescribed true if the dataset contains a description. Otherwise, this class made the information.
     * @param needs       the profiles that this profile needs, from the description
     */
    record Profile(String name, boolean isDescribed, List<String> needs, List<Need> found, List<String> shapes, List<Finding> findings) {
    }

    private final Schemas schemas;
    private final Map<String, Graph> graphs = new TreeMap<>();
    private final Map<String, ProfileDescription> descriptions;
    /** For each class and property, the short names of the schemas that contain it. */
    private final Map<Node, Set<String>> declared = new HashMap<>();
    private final Map<String, Integer> sizes = new HashMap<>();
    /** For each class, its direct subclasses, by the short name of the schema. */
    private final Map<Node, Map<String, Set<Node>>> subclasses = new HashMap<>();
    private final Map<String, Long> reach = new HashMap<>();
    private final Set<String> namespaces = new TreeSet<>();
    private final Map<String, Set<String>> declaredNeeds = new TreeMap<>();
    private final Map<String, ShapesSet> sets = new TreeMap<>();
    private final List<Profile> profiles = new ArrayList<>();

    /** The names in the shapes of one graph. */
    private record Terms(List<String> iris, Set<Node> known, Set<Node> classes, boolean header, List<String> unknown) {
    }

    ProfileCatalog(Schemas schemas, Map<String, ProfileDescription> descriptions, Map<String, Graph> shapes) {
        this.schemas = schemas;
        this.descriptions = new TreeMap<>(descriptions);
        schemas.graphs().forEach(this::readSchema);
        for (var name : graphs.keySet()) {
            var description = descriptions.get(name);
            var needs = new TreeSet<String>();
            if (description != null) {
                description.needs().forEach(iri -> findProfile(iri).ifPresent(needs::add));
            }
            declaredNeeds.put(name, needs);
        }
        var terms = new TreeMap<String, Terms>();
        shapes.forEach((graph, content) -> terms.put(graph, terms(content)));
        readReach();
        terms.forEach((graph, found) -> sets.put(graph, set(graph, found)));
        // The first step finds what each profile needs. With this knowledge, the second step finds the profile of more sets.
        graphs.keySet().stream().filter(name -> !descriptions.containsKey(name)).forEach(name -> declaredNeeds.put(name, sets.values().stream()
                .filter(set -> set.profiles().equals(List.of(name))).flatMap(set -> set.needs().stream()).map(Need::profile).collect(Collectors.toCollection(TreeSet::new))));
        terms.forEach((graph, found) -> sets.put(graph, set(graph, found)));
        graphs.keySet().forEach(name -> profiles.add(profile(name)));
    }

    // Read

    private void readSchema(String name, Graph graph) {
        graphs.put(name, graph);
        int size = 0;
        for (var type : List.of(RDFS.Class.asNode(), RDF.Property.asNode())) {
            for (var term : graph.find(Node.ANY, RDF.type.asNode(), type).mapWith(t -> t.getSubject()).filterKeep(Node::isURI).toList()) {
                declared.computeIfAbsent(term, t -> new TreeSet<>()).add(name);
                namespaces.add(term.getURI().substring(0, term.getURI().lastIndexOf('#') + 1));
                size++;
            }
        }
        namespaces.remove("");
        sizes.put(name, size);
        graph.find(Node.ANY, RDFS.subClassOf.asNode(), Node.ANY).forEach(t ->
                subclasses.computeIfAbsent(t.getObject(), c -> new TreeMap<>()).computeIfAbsent(name, n -> new java.util.HashSet<>()).add(t.getSubject()));
    }

    /** A dependency refers to the profile without a version. */
    private java.util.Optional<String> findProfile(String iri) {
        return descriptions.values().stream().filter(item -> iri.equals(item.iri()) || iri.equals(item.version())).map(ProfileDescription::name)
                .filter(graphs::containsKey).findFirst()
                .or(() -> graphs.entrySet().stream().filter(entry -> entry.getValue().contains(org.apache.jena.graph.NodeFactory.createURI(iri),
                        RDF.type.asNode(), OWL2.Ontology.asNode())).map(Map.Entry::getKey).findFirst())
                .or(() -> schemas.find(iri));
    }

    private Terms terms(Graph shapes) {
        var iris = shapes.find(Node.ANY, OWL2.versionIRI.asNode(), Node.ANY).mapWith(t -> WorkingData.text(t.getObject())).toList().stream().sorted().toList();
        var classes = schemas.vocabulary().getShaclClassDependencies(shapes);
        var all = Stream.concat(classes.stream(), schemas.vocabulary().getShaclPropertyDependencies(shapes).stream()).filter(Node::isURI)
                .collect(Collectors.toCollection(() -> new TreeSet<>(Comparator.comparing(Node::getURI))));
        var known = new TreeSet<Node>(Comparator.comparing(Node::getURI));
        var unknown = new TreeSet<String>();
        boolean header = false;
        for (var term : all) {
            if (HEADER_VOCABULARIES.stream().anyMatch(term.getURI()::startsWith)) {
                header = true;
            } else if (declared.containsKey(term)) {
                known.add(term);
            } else if (namespaces.stream().anyMatch(term.getURI()::startsWith)) {
                unknown.add(term.getURI());
            }
        }
        var targets = classes.stream().filter(known::contains).collect(Collectors.toSet());
        return new Terms(iris, known, targets, header, List.copyOf(unknown));
    }

    /** Count for each schema the classes of other schemas that get subclasses from it. The equipment has the highest number. */
    private void readReach() {
        subclasses.forEach((type, children) -> children.keySet().forEach(name -> reach.merge(name, declared.getOrDefault(type, Set.of()).stream()
                .filter(other -> !other.equals(name) && !children.getOrDefault(other, Set.of()).containsAll(children.get(name))).count(), Long::sum)));
    }

    // Find the profile of a set, and what it needs

    private ShapesSet set(String graph, Terms terms) {
        var listed = new TreeMap<String, Role>();
        descriptions.values().stream().filter(item -> graphs.containsKey(item.name())).forEach(item -> item.resources().stream()
                .filter(resource -> resource.role() != Role.VOCABULARY && isMeant(resource, graph, terms)).findFirst()
                .ifPresent(resource -> listed.put(item.name(), resource.role())));
        if (!listed.isEmpty()) {
            // The description of the equipment by ENTSO-E also contains the shapes of the boundary. They give incorrect results for usual equipment.
            var meant = listed.keySet().stream().filter(name -> isNamed(name, terms)).toList();
            if (!meant.isEmpty()) {
                listed.keySet().retainAll(meant);
            }
            var needs = needs(listed.keySet(), terms);
            var role = listed.containsValue(Role.CONSTRAINTS) ? Role.CONSTRAINTS : Role.VALIDATION;
            return new ShapesSet(graph, terms.iris(), List.copyOf(listed.keySet()), role, true, needs, terms.header(), terms.unknown());
        }
        var owners = owners(terms);
        var needs = owners.isEmpty() ? List.<Need>of() : needs(owners, terms);
        boolean isAlone = !owners.isEmpty() && needs.stream().allMatch(need -> need.kind().equals("hierarchy"));
        return new ShapesSet(graph, terms.iris(), List.copyOf(owners), isAlone ? Role.CONSTRAINTS : Role.VALIDATION, false,
                needs, terms.header(), terms.unknown());
    }

    private static boolean isMeant(Resource resource, String graph, Terms terms) {
        return terms.iris().contains(resource.iri()) || resource.iri().equals(graph)
                || resource.file() != null && resource.file().replaceFirst("\\.[a-z]+$", "").replaceFirst("(?i)[-_.]SHACL$", "").equals(graph.substring(SHAPES.length()));
    }

    /** The profiles that a set without a description belongs to. If the result is empty, it belongs to all data together. */
    private Set<String> owners(Terms terms) {
        if (terms.known().isEmpty()) {
            // For example, shapes for all identifiers, or only for the headers.
            return Set.of();
        }
        var complete = names().filter(name -> terms.known().stream().allMatch(term -> declared.get(term).contains(name))).toList();
        // Shapes for names that most profiles contain, for example for IdentifiedObject.name, belong to all profiles.
        if (complete.size() > 2) {
            return Set.of();
        }
        if (!complete.isEmpty()) {
            // The equipment and the state variables both contain cim:Switch. Only the IRI of the shapes can tell which one is meant.
            var meant = complete.stream().filter(name -> isNamed(name, terms)).toList();
            return new TreeSet<>(meant.isEmpty() ? complete : meant);
        }
        var cover = cover(terms.known(), Set.of());
        // The shapes belong to the profile that needs all others, for example SV and not EQ.
        return cover.stream().filter(name -> closure(List.of(name)).containsAll(cover)).findFirst()
                .or(() -> cover.stream().filter(name -> isNamed(name, terms)).findFirst()).map(Set::of).orElse(Set.of());
    }

    /** Test if the IRI of the shapes starts with the IRI of a profile without its version. ENTSO-E does this. */
    private boolean isNamed(String name, Terms terms) {
        return graphs.get(name).find(Node.ANY, OWL2.versionIRI.asNode(), Node.ANY).mapWith(t -> t.getObject().toString()).toList().stream()
                .map(iri -> iri.substring(0, iri.lastIndexOf('/') + 1)).anyMatch(start -> start.length() > 8 && terms.iris().stream().anyMatch(iri -> iri.startsWith(start)));
    }

    private Stream<String> names() {
        return graphs.keySet().stream().filter(name -> !name.equals(HEADER));
    }

    private List<Need> needs(Set<String> owners, Terms terms) {
        var foreign = terms.known().stream().filter(term -> declared.get(term).stream().noneMatch(owners::contains)).toList();
        var preferred = closure(owners);
        var cover = cover(foreign, preferred);
        var needs = new ArrayList<Need>();
        for (var name : cover) {
            needs.add(new Need(name, "vocabulary", foreign.stream().filter(term -> declared.get(term).contains(name)).map(Node::getURI).limit(MAX_TERMS).toList()));
        }
        hierarchy(owners, terms, Stream.concat(preferred.stream(), cover.stream()).collect(Collectors.toSet())).ifPresent(needs::add);
        return List.copyOf(needs);
    }

    /** If a shape selects a class and only other schemas contain its subclasses, exactly one of these schemas is necessary. */
    private java.util.Optional<Need> hierarchy(Set<String> owners, Terms terms, Set<String> known) {
        var suppliers = new HashMap<String, Integer>();
        var causes = new HashMap<String, List<String>>();
        for (var type : terms.classes()) {
            var own = subclassesOf(type, owners::contains).size();
            if (subclassesOf(type, name -> owners.contains(name) || known.contains(name)).size() > own) {
                // A schema that the context contains already supplies the subclasses.
                continue;
            }
            names().filter(name -> !owners.contains(name)).forEach(name -> {
                int more = subclassesOf(type, item -> owners.contains(item) || item.equals(name)).size() - own;
                if (more > 0) {
                    suppliers.merge(name, more, Integer::sum);
                    causes.computeIfAbsent(name, n -> new ArrayList<>()).add(type.getURI());
                }
            });
        }
        return suppliers.entrySet().stream().max(Comparator.<Map.Entry<String, Integer>>comparingLong(entry -> reach.getOrDefault(entry.getKey(), 0L))
                .thenComparing(Map.Entry.comparingByValue()).thenComparing(Map.Entry.<String, Integer>comparingByKey().reversed()))
                .map(best -> new Need(best.getKey(), "hierarchy", causes.get(best.getKey()).stream().sorted().limit(MAX_TERMS).toList()));
    }

    private Set<Node> subclassesOf(Node type, Predicate<String> isUsed) {
        var found = new java.util.HashSet<Node>();
        var next = new java.util.ArrayDeque<>(List.of(type));
        while (!next.isEmpty()) {
            subclasses.getOrDefault(next.pop(), Map.of()).forEach((name, children) -> {
                if (isUsed.test(name)) {
                    children.stream().filter(found::add).forEach(next::add);
                }
            });
        }
        return found;
    }

    /** The smallest set of profiles that contains all names. If more than one is possible, the preferred profiles come first. */
    private List<String> cover(Collection<Node> terms, Set<String> preferred) {
        var open = terms.stream().map(declared::get).collect(Collectors.toSet());
        var candidates = open.stream().flatMap(Set::stream).distinct().sorted(Comparator.<String, Boolean>comparing(name -> !preferred.contains(name))
                .thenComparing(name -> -sizes.get(name)).thenComparing(Comparator.naturalOrder())).toList();
        for (int size = 0; size <= Math.min(candidates.size(), 4); size++) {
            var found = cover(open, candidates, 0, size, new ArrayList<>());
            if (found != null) {
                return found.stream().sorted().toList();
            }
        }
        // So many profiles are unusual. Then a result that is not the smallest is sufficient.
        var result = new TreeSet<String>();
        var rest = new java.util.HashSet<>(open);
        while (!rest.isEmpty()) {
            var best = candidates.stream().max(Comparator.comparingLong(name -> rest.stream().filter(set -> set.contains(name)).count())).orElseThrow();
            result.add(best);
            rest.removeIf(set -> set.contains(best));
        }
        return List.copyOf(result);
    }

    private static List<String> cover(Set<Set<String>> open, List<String> candidates, int from, int size, List<String> chosen) {
        if (size == 0) {
            return open.stream().allMatch(set -> set.stream().anyMatch(chosen::contains)) ? List.copyOf(chosen) : null;
        }
        for (int i = from; i <= candidates.size() - size; i++) {
            chosen.add(candidates.get(i));
            var found = cover(open, candidates, i + 1, size - 1, chosen);
            chosen.removeLast();
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** The profiles, and all profiles that they need directly or indirectly. A cycle is possible. */
    Set<String> closure(Collection<String> names) {
        var result = new TreeSet<String>();
        var next = new java.util.ArrayDeque<>(names);
        while (!next.isEmpty()) {
            var name = next.pop();
            if (result.add(name)) {
                next.addAll(declaredNeeds.getOrDefault(name, Set.of()));
            }
        }
        return result;
    }

    // Results

    private Profile profile(String name) {
        var own = sets.values().stream().filter(set -> set.profiles().contains(name)).toList();
        var found = new LinkedHashMap<String, Need>();
        own.stream().flatMap(set -> set.needs().stream()).filter(need -> !need.profile().equals(name)).forEach(need -> found.merge(need.kind() + need.profile(), need,
                (a, b) -> new Need(a.profile(), a.kind(), Stream.concat(a.terms().stream(), b.terms().stream()).distinct().sorted().limit(MAX_TERMS).toList())));
        var description = descriptions.get(name);
        var needs = description != null ? List.copyOf(declaredNeeds.get(name)) : found.values().stream().map(Need::profile).distinct().sorted().toList();
        return new Profile(name, description != null, needs, List.copyOf(found.values()), own.stream().map(ShapesSet::graph).toList(),
                description == null ? List.of() : findings(description, own, found.values()));
    }

    // [impl->dsn~profile-findings~1]
    private List<Finding> findings(ProfileDescription description, List<ShapesSet> own, Collection<Need> found) {
        var findings = new ArrayList<Finding>();
        var name = description.name();
        var versions = schemas.list().stream().filter(info -> info.name().equals(name)).flatMap(info -> info.versions().stream()).toList();
        if (description.version() != null && !versions.isEmpty() && !versions.contains(description.version())) {
            findings.add(new Finding("PROF-001", "error", "The description is for the version " + description.version() + ", but the schema has the version " + versions + "."));
        }
        for (var resource : description.resources()) {
            if (resource.role() != Role.VOCABULARY && sets.values().stream().noneMatch(set -> isMeant(resource, set.graph(), new Terms(set.iris(), Set.of(), Set.of(), false, List.of())))) {
                findings.add(new Finding("PROF-002", "warning", "The dataset does not contain the shapes " + (resource.file() == null ? resource.iri() : resource.file()) + "."));
            }
        }
        var others = sets.values().stream().filter(set -> !set.profiles().contains(name) && description.resources().stream()
                .anyMatch(item -> item.role() != Role.VOCABULARY && isMeant(item, set.graph(), new Terms(set.iris(), Set.of(), Set.of(), false, List.of())))).toList();
        if (!others.isEmpty()) {
            findings.add(new Finding("PROF-014", "info", "The IRI of these shapes contains a different profile, thus they apply only to that profile: "
                    + others.stream().map(ShapesSet::name).collect(Collectors.joining(", ")) + "."));
        }
        for (var iri : description.needs()) {
            if (findProfile(iri).isEmpty()) {
                findings.add(new Finding("PROF-004", "error", "The dataset has no schema for the necessary profile " + iri + "."));
            }
        }
        var declaredClosure = closure(List.of(name));
        for (var need : found) {
            if (!declaredClosure.contains(need.profile())) {
                findings.add(new Finding(need.kind().equals("vocabulary") ? "PROF-010" : "PROF-011", "warning", "The shapes use names from " + need.profile()
                        + ", but the description does not contain this profile. Examples: " + need.terms().stream().limit(3).map(ProfileCatalog::localName).collect(Collectors.joining(", ")) + "."));
            }
        }
        for (var need : declaredNeeds.get(name)) {
            if (!own.isEmpty() && found.stream().noneMatch(item -> item.profile().equals(need))) {
                findings.add(new Finding("PROF-012", "info", "The description contains the profile " + need + ", but no shapes use a name that only this profile has."));
            }
            if (closure(List.of(need)).contains(name)) {
                findings.add(new Finding("PROF-013", "warning", "The profiles " + name + " and " + need + " need each other."));
            }
        }
        return List.copyOf(findings);
    }

    private static String localName(String iri) {
        return iri.substring(Math.max(iri.lastIndexOf('#'), iri.lastIndexOf('/')) + 1);
    }

    List<Profile> profiles() {
        return List.copyOf(profiles);
    }

    Collection<ShapesSet> sets() {
        return sets.values();
    }

    /**
     * One validation: one set of shapes and the data that it needs.
     *
     * @param graphs   the names of the graphs with the data
     * @param schemas  the schemas that supply the subclasses
     * @param missing  necessary profiles whose data does not exist in the context
     */
    record Run(ShapesSet set, List<String> graphs, List<String> schemas, List<String> missing) {
    }

    /** A set of shapes that does not apply to the context. */
    record Skipped(ShapesSet set, String reason) {
    }

    record Plan(List<Run> runs, List<Skipped> skipped) {
    }

    /**
     * Data for a validation.
     *
     * @param profiles for each profile, the names of the graphs that contain its data
     * @param headers  the names of the graphs with headers
     * @param shared   boundaries and common data, which each grid can refer to
     * @param solved   true if the data contains the result of a power flow
     */
    record Data(Map<String, Set<String>> profiles, Set<String> headers, Set<String> shared, boolean solved) {
    }

    /** Select the data for each set of shapes. A set for more than one profile operates one time on the data of all of them. */
    // [impl->dsn~validation-plan~1]
    Plan plan(Data data, Predicate<ShapesSet> isSelected) {
        var runs = new ArrayList<Run>();
        var skipped = new ArrayList<Skipped>();
        for (var set : sets.values()) {
            if (!isSelected.test(set)) {
                continue;
            }
            // ENTSO-E writes this condition only into the names of the files.
            if (set.name().contains("NotSolvedMAS") ? data.solved() : set.name().contains("SolvedMAS") && !data.solved()) {
                skipped.add(new Skipped(set, data.solved() ? "These shapes are for data without the result of a power flow." : "These shapes need the result of a power flow."));
                continue;
            }
            var graphs = new TreeSet<String>();
            var used = new TreeSet<String>();
            var missing = new TreeSet<String>();
            if (set.profiles().isEmpty()) {
                data.profiles().forEach((name, own) -> {
                    graphs.addAll(own);
                    used.add(name);
                });
                graphs.addAll(data.headers());
                graphs.addAll(data.shared());
                used.addAll(closure(List.copyOf(used)));
            } else {
                boolean isHeader = set.profiles().contains(HEADER);
                set.profiles().forEach(name -> graphs.addAll(data.profiles().getOrDefault(name, Set.of())));
                if (graphs.isEmpty() && !(isHeader && !data.headers().isEmpty())) {
                    skipped.add(new Skipped(set, "There is no data with the profile " + String.join(", ", set.profiles()) + "."));
                    continue;
                }
                if (isHeader || set.header()) {
                    graphs.addAll(data.headers());
                }
                used.addAll(closure(set.profiles()));
                var needed = new TreeSet<>(set.needs().stream().filter(need -> need.kind().equals("vocabulary")).map(Need::profile).toList());
                set.needs().stream().map(Need::profile).forEach(used::add);
                if (set.role() == Role.VALIDATION) {
                    needed.addAll(used);
                }
                for (var name : needed) {
                    var own = data.profiles().getOrDefault(name, Set.of());
                    graphs.addAll(own);
                    if (own.isEmpty() && !set.profiles().contains(name) && set.needs().stream().anyMatch(need -> need.profile().equals(name))) {
                        missing.add(name);
                    }
                }
                if (!isHeader) {
                    graphs.addAll(data.shared());
                }
            }
            if (!graphs.isEmpty()) {
                runs.add(new Run(set, List.copyOf(graphs), used.stream().filter(this.graphs::containsKey).toList(), List.copyOf(missing)));
            }
        }
        return new Plan(runs, skipped);
    }

    /** The statements rdfs:subClassOf of some schemas. */
    List<org.apache.jena.graph.Triple> inheritance(Collection<String> names) {
        return names.stream().filter(graphs::containsKey).flatMap(name -> graphs.get(name).find(Node.ANY, RDFS.subClassOf.asNode(), Node.ANY).toList().stream())
                .filter(t -> t.getSubject().isURI() && t.getObject().isURI()).distinct().toList();
    }

    /** The description from the dataset. If there is none, make a new one. */
    ProfileDescription description(String name, boolean isNew) {
        var stored = descriptions.get(name);
        if (stored != null && !isNew) {
            return stored;
        }
        var info = schemas.list().stream().filter(item -> item.name().equals(name)).findFirst().orElseThrow(() -> schemas.missing("the profile " + name));
        var version = info.versions().isEmpty() ? null : info.versions().getFirst();
        var resources = new ArrayList<Resource>();
        resources.add(new Resource((version != null ? version : Schemas.START + name) + "/vocabulary", Role.VOCABULARY, null));
        // Shapes without a profile examine all data together. Thus each description contains them.
        sets.values().stream().filter(set -> set.profiles().contains(name) || set.profiles().isEmpty()).forEach(set ->
                resources.add(new Resource(set.iris().size() == 1 ? set.iris().getFirst() : set.graph(), set.role(), set.name())));
        var found = profiles.stream().filter(item -> item.name().equals(name)).flatMap(item -> item.found().stream()).map(Need::profile).distinct().sorted().toList();
        var needs = found.stream().map(other -> graphs.get(other).find(Node.ANY, RDF.type.asNode(), OWL2.Ontology.asNode()).mapWith(t -> t.getSubject().toString())
                .nextOptional().orElse(Schemas.START + other)).toList();
        return ProfileDescription.create(name, graphs.get(name), version, needs, resources);
    }
}
