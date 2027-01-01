package io.github.arnebdt.cimnemom.core.exchange;

import io.github.arnebdt.cimnemom.core.grid.Schema;
import io.github.arnebdt.cimnemom.core.store.GraphPacker;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.vocabulary.RDF;

/**
 * Divides the objects of one file between its profiles. Each property goes to the first profile that has it for the class of the object. The type of
 * an object goes to each profile with one of its properties. In CIMXML, the statements about one object follow its type.
 */
final class ProfileSplit {

    private record Target(String profile, Schema schema, GraphPacker graph) {
    }

    private record Use(Node type, Node property) {
    }

    private final List<Target> targets;
    private final Map<Use, Target> known = new HashMap<>();
    /** The properties that no schema describes. */
    private final Set<String> unknown = new TreeSet<>();
    private Triple type;
    private final Set<Target> typed = new HashSet<>();
    private Target last;

    /** @param schemas the profiles of the file in the sequence of the administrator */
    ProfileSplit(Map<String, Schema> schemas) {
        targets = schemas.entrySet().stream().map(entry -> new Target(entry.getKey(), entry.getValue(), new GraphPacker())).toList();
        last = targets.getFirst();
    }

    void add(Triple triple) {
        if (triple.getSubject().isBlank()) {
            // It belongs to the property before it.
            last.graph().accept(last.schema().withDatatype(triple));
            return;
        }
        if (triple.getPredicate().equals(RDF.type.asNode())) {
            end();
            type = triple;
            return;
        }
        last = type == null ? targets.getFirst() : known.computeIfAbsent(new Use(type.getObject(), triple.getPredicate()), this::target);
        if (type != null && typed.add(last)) {
            last.graph().accept(type);
        }
        last.graph().accept(last.schema().withDatatype(triple));
    }

    private Target target(Use use) {
        return targets.stream().filter(target -> target.schema().permits(use.type(), use.property())).findFirst().orElseGet(() -> {
            unknown.add(use.property().getURI());
            return targets.getFirst();
        });
    }

    /** An object without a property goes to the first profile with its class. */
    private void end() {
        if (type != null && typed.isEmpty()) {
            targets.stream().filter(target -> target.schema().contains(type.getObject())).findFirst().orElse(targets.getFirst()).graph().accept(type);
        }
        type = null;
        typed.clear();
    }

    Set<String> unknown() {
        return unknown;
    }

    /** The content of each profile. A profile without content is absent. */
    Map<String, Graph> graphs() {
        end();
        var graphs = new LinkedHashMap<String, Graph>();
        for (var target : targets) {
            var graph = target.graph().pack();
            if (!graph.isEmpty()) {
                graphs.put(target.profile(), graph);
            }
        }
        return graphs;
    }
}
