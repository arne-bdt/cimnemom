package io.github.arnebdt.cimnemom.nmm.move;

import io.github.arnebdt.cimnemom.nmm.move.MovePreview.BorderOption;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.sparql.core.Var;
import org.apache.jena.sparql.modify.request.UpdateDeleteWhere;
import org.apache.jena.sparql.modify.request.UpdateModify;
import org.apache.jena.sparql.syntax.PatternVars;
import org.apache.jena.update.UpdateFactory;
import org.apache.jena.update.UpdateRequest;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * Two SPARQL updates that make and remove a boundary point. They contain all names of classes. The program knows only their parameters.
 *
 * @param id      the start of the names of the two files
 * @param title   the name for the user
 * @param link    the property from the equipment to the node
 * @param needs   the classes and the properties that the boundary must be able to contain
 * @param busbars the classes that make a node to the center of a substation
 * @param injections the classes of the equipment that only a border needs. Such equipment alone does not keep a boundary point.
 * @param reads   the classes of the source and the target whose objects the template needs, also if they are not near the node
 * @param options the possible containers of the node. The first one is the usual one.
 * @param make    makes a boundary point
 * @param remove  removes a boundary point that only one authority still uses, or null
 */
// [impl->dsn~move-border-templates~2]
record BorderTemplate(String id, String title, Node link, Set<Node> needs, Set<Node> busbars, Set<Node> injections, Set<Node> reads, List<BorderOption> options, UpdateRequest make, UpdateRequest remove) {

    /** The text of the two files. The namespace of CIM is only known together with the dataset. */
    record Source(String id, String make, String remove) {
    }

    private static final String DIRECTORY = "border-templates";
    private static final String MAKE = ".make.ru";
    private static final String REMOVE = ".remove.ru";
    private static final String MARK = "CIM_NAMESPACE";
    private static final Pattern DETAIL = Pattern.compile("(?m)^# @(\\w+)\\s+(.+?)\\s*$");
    private static final Pattern OPTION = Pattern.compile("([A-Za-z0-9_-]+)\\s+\"([^\"]+)\"");
    /** A variable for a graph: the role and the profile */
    private static final Pattern GRAPH = Pattern.compile("(from|to|boundary|result)_([A-Za-z0-9.-]+)");
    /** A new identifier */
    static final Pattern NEW = Pattern.compile("new_[A-Za-z0-9_]+");
    private static final Set<String> OWN_GRAPHS = Set.of("work", "notes", "shared");
    private static final Set<String> VALUES = Set.of("node", "option", "from", "to");
    private static final Pattern GRAPH_NAME = Pattern.compile("(?i)GRAPH\\s+\\?([A-Za-z0-9_]+)");

    /** Read all templates of a directory. Without one, the templates of the program apply. */
    static List<Source> read(Path directory) {
        var texts = new TreeMap<String, String>();
        try {
            if (directory == null) {
                for (var file : new PathMatchingResourcePatternResolver().getResources("classpath*:/" + DIRECTORY + "/*.ru")) {
                    try (var in = file.getInputStream()) {
                        texts.put(file.getFilename(), text(in));
                    }
                }
            } else {
                try (var files = Files.list(directory)) {
                    for (var name : files.map(file -> directory.relativize(file).toString()).filter(name -> name.endsWith(".ru")).toList()) {
                        texts.put(name, Files.readString(directory.resolve(name)));
                    }
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("The service cannot read the templates of the setting nmm.moves.templates-directory.", e);
        }
        return texts.keySet().stream().filter(name -> name.endsWith(MAKE)).map(name -> {
            var id = name.substring(0, name.length() - MAKE.length());
            var files = new Source(id, texts.get(name), texts.get(id + REMOVE));
            // An error must be known at the start, and not at the first move.
            of(files, "http://example.org/cim#");
            return files;
        }).toList();
    }

    private static String text(InputStream in) throws IOException {
        return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }

    /** @param cim the namespace of CIM in the dataset */
    static BorderTemplate of(Source files, String cim) {
        var make = parse(files.id() + MAKE, files.make(), cim);
        var details = new HashMap<String, List<String>>();
        DETAIL.matcher(files.make()).results().forEach(item -> details.computeIfAbsent(item.group(1), name -> new ArrayList<>()).add(item.group(2)));
        var links = names(make, details.get("link"), files.id());
        var options = details.getOrDefault("option", List.of()).stream().map(OPTION::matcher).filter(item -> item.matches()).map(item -> new BorderOption(item.group(1), item.group(2))).toList();
        if (links.size() != 1 || options.isEmpty()) {
            throw incorrect(files.id() + MAKE, "It needs one line \"# @link PROPERTY\", and one line \"# @option NAME \\\"TEXT\\\"\" or more.", null);
        }
        return new BorderTemplate(files.id(), String.join(" ", details.getOrDefault("title", List.of(files.id()))), links.iterator().next(), names(make, details.get("needs"), files.id()),
                names(make, details.get("busbar"), files.id()), names(make, details.get("injection"), files.id()), names(make, details.get("reads"), files.id()), options, make, files.remove() == null ? null : parse(files.id() + REMOVE, files.remove(), cim));
    }

    private static UpdateRequest parse(String file, String text, String cim) {
        UpdateRequest request;
        try {
            request = UpdateFactory.create(text.replace(MARK, cim));
        } catch (RuntimeException e) {
            throw incorrect(file, e.getMessage(), e);
        }
        // A template operates only on the graphs in memory. For example, it must not read a file.
        if (request.getOperations().stream().anyMatch(item -> !(item instanceof UpdateModify || item instanceof UpdateDeleteWhere))) {
            throw incorrect(file, "It can contain only INSERT and DELETE with WHERE.", null);
        }
        examineVariables(file, request);
        return request;
    }

    /** A variable with an incorrect name has no value. SPARQL then does nothing, and it gives no message. */
    private static void examineVariables(String file, UpdateRequest request) {
        GRAPH_NAME.matcher(request.toString()).results().map(item -> item.group(1)).filter(name -> !OWN_GRAPHS.contains(name) && !GRAPH.matcher(name).matches()).findFirst().ifPresent(name -> {
            throw incorrect(file, "The service does not know the graph ?" + name + ". Use ?from_PROFILE, ?to_PROFILE, ?boundary_PROFILE, ?result_PROFILE, ?shared, ?work or ?notes.", null);
        });
        for (var operation : request.getOperations()) {
            if (operation instanceof UpdateModify update) {
                var known = PatternVars.vars(update.getWherePattern());
                Stream.concat(update.getInsertQuads().stream(), update.getDeleteQuads().stream()).flatMap(quad -> Stream.of(quad.getGraph(), quad.getSubject(), quad.getPredicate(), quad.getObject()))
                        .filter(node -> node.isVariable() && !known.contains(Var.alloc(node)) && !isParameter(node.getName())).findFirst().ifPresent(node -> {
                            throw incorrect(file, "The variable ?" + node.getName() + " has no value. It is not in WHERE, and the service does not know it.", null);
                        });
            }
        }
    }

    private static boolean isParameter(String name) {
        return VALUES.contains(name) || OWN_GRAPHS.contains(name) || NEW.matcher(name).matches() || GRAPH.matcher(name).matches();
    }

    private static Set<Node> names(UpdateRequest request, List<String> lines, String id) {
        return lines == null ? Set.of() : lines.stream().flatMap(line -> Arrays.stream(line.split("[\\s,]+"))).map(name -> {
            var iri = request.getPrefixMapping().expandPrefix(name);
            if (iri.equals(name) && !name.contains("//")) {
                throw incorrect(id + MAKE, "The prefix of " + name + " is not known.", null);
            }
            return NodeFactory.createURI(iri);
        }).collect(Collectors.toCollection(HashSet::new));
    }

    private static IllegalArgumentException incorrect(String file, String reason, Exception cause) {
        return new IllegalArgumentException("The template " + file + " of the setting nmm.moves.templates-directory is incorrect. " + reason, cause);
    }

    /** The graphs that an update uses: the role and the profile for each variable. */
    static Map<Var, List<String>> graphs(UpdateRequest request) {
        return variables(request, GRAPH).entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey, item -> {
            var parts = GRAPH.matcher(item.getValue());
            parts.matches();
            return List.of(parts.group(1), parts.group(2));
        }));
    }

    static Map<Var, String> variables(UpdateRequest request, Pattern pattern) {
        // The text of the update contains each variable, also the ones in a subquery.
        return Pattern.compile("\\?([A-Za-z0-9_]+)").matcher(request.toString()).results().map(item -> item.group(1)).filter(name -> pattern.matcher(name).matches()).distinct()
                .sorted(Comparator.naturalOrder()).collect(Collectors.toMap(Var::alloc, name -> name));
    }

    /** The profiles of the graphs of a role in both updates. */
    Set<String> profiles(String role) {
        var result = new HashSet<String>();
        for (var update : Arrays.asList(make, remove)) {
            if (update != null) {
                graphs(update).values().stream().filter(item -> item.getFirst().equals(role)).forEach(item -> result.add(item.getLast()));
            }
        }
        return result;
    }

    boolean hasOption(String option) {
        return options.stream().anyMatch(item -> item.id().equals(option));
    }
}
