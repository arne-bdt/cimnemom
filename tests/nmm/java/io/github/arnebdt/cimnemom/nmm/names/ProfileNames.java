package io.github.arnebdt.cimnemom.nmm.names;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;

/** The names of classes, properties and values in the RDFS files of some profiles. */
final class ProfileNames {

    /** The namespaces of CIM, of ENTSO-E, of the network codes and of the supplied profiles. The names in all other namespaces need no profile. */
    private static final Pattern NAMESPACE = Pattern.compile("http://iec\\.ch/TC57/(?!1999/|NonStandard/|ns/CIM/).*#|http://entsoe\\.eu/CIM/SchemaExtension/.*#"
            + "|https://cim4\\.eu/ns/.*#|https://cim\\.ucaiug\\.io/ns.*#|https://github\\.com/SOPTIM/cimnemom/[\\w-]+#");
    private static final Pattern LOCAL_NAME = Pattern.compile("[A-Za-z_][\\w-]*(\\.[\\w-]+)*");

    private final Map<String, Set<String>> namespaces = new HashMap<>();
    private final Map<String, Set<String>> prefixes = new HashMap<>();
    private final Set<String> all = new HashSet<>();
    private final Set<String> endings = new HashSet<>();

    static boolean isExamined(String namespace) {
        return NAMESPACE.matcher(namespace).matches();
    }

    /** Read all RDF files of some directories. */
    static ProfileNames read(Collection<Path> directories) throws IOException {
        var result = new ProfileNames();
        for (var directory : directories) {
            for (var file : files(directory)) {
                var graph = GraphMemFactory.createDefaultGraph();
                RDFParser.source(file).lang(Lang.RDFXML).base("http://example.org/").parse(graph);
                result.add(graph);
            }
        }
        return result;
    }

    static List<Path> files(Path directory) throws IOException {
        try (var files = Files.walk(directory)) {
            return files.filter(file -> file.toString().endsWith(".rdf")).sorted().toList();
        }
    }

    private void add(Graph graph) {
        graph.stream().map(triple -> triple.getSubject()).filter(Node::isURI).map(Node::getURI).distinct().forEach(iri -> {
            int end = iri.indexOf('#') + 1;
            if (isExamined(iri.substring(0, end)) && LOCAL_NAME.matcher(iri.substring(end)).matches()) {
                add(iri.substring(0, end), iri.substring(end));
            }
        });
        graph.getPrefixMapping().getNsPrefixMap().forEach((prefix, namespace) -> {
            if (isExamined(namespace)) {
                prefixes.computeIfAbsent(prefix, key -> new HashSet<>()).add(namespace);
            }
        });
    }

    private void add(String namespace, String name) {
        namespaces.computeIfAbsent(namespace, key -> new HashSet<>()).add(name);
        all.add(name);
        int dot = name.indexOf('.');
        if (dot > 0) {
            endings.add(name.substring(dot + 1));
        }
    }

    /** These names together with others. */
    ProfileNames with(ProfileNames other) {
        var result = new ProfileNames();
        for (var names : List.of(this, other)) {
            names.namespaces.forEach((namespace, locals) -> locals.forEach(name -> result.add(namespace, name)));
            names.prefixes.forEach((prefix, values) -> result.prefixes.computeIfAbsent(prefix, key -> new HashSet<>()).addAll(values));
        }
        return result;
    }

    int size() {
        return namespaces.values().stream().mapToInt(Set::size).sum();
    }

    boolean hasNamespace(String namespace) {
        return namespaces.containsKey(namespace);
    }

    boolean hasPrefix(String prefix) {
        return prefixes.containsKey(prefix);
    }

    /** The namespaces that the files use for a prefix. */
    Set<String> namespaces(String prefix) {
        return prefixes.getOrDefault(prefix, Set.of());
    }

    boolean contains(String namespace, String name) {
        return namespaces.getOrDefault(namespace, Set.of()).contains(name);
    }

    /** If one of the namespaces contains the name. */
    boolean contains(String name) {
        return all.contains(name);
    }

    /** If the name of a property or of a value has this text after its point. */
    boolean hasEnding(String ending) {
        return endings.contains(ending);
    }
}
