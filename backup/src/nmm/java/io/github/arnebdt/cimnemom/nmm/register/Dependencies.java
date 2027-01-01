package io.github.arnebdt.cimnemom.nmm.register;

import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData.Link;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;

/**
 * Finds the exact versions of the data that some data uses.
 *
 * <p>An export can give a new identifier to data that did not change, because the data that it uses changed. The link in the
 * data then refers to the old commit, and the header of the exchanged model refers to the new one. The header is correct for each
 * user of the exchanged model. This class calls such commits "exact". They are more important than a link at a deeper level.
 */
// [impl->dsn~exact-dependencies~2]
public final class Dependencies {

    /** The other data that some data uses, and the information if a different version of it is current. */
    public record Use(Node graph, UUID revision, boolean isOutdated) {
    }

    private final Function<Collection<String>, Map<String, Register.Entry>> register;
    private final Predicate<String> isInternal;
    /** The results of the register. The value is null if the register does not contain the identifier. */
    private final Map<String, Register.Entry> known = new HashMap<>();

    /** @param isInternal tells if a profile is internal */
    public Dependencies(Function<Collection<String>, Map<String, Register.Entry>> register, Predicate<String> isInternal) {
        this.register = register;
        this.isInternal = isInternal;
    }

    /** Find exchanged models. The result has the sequence of the identifiers. */
    public Map<String, Register.Entry> models(Collection<String> ids) {
        var unknown = ids.stream().filter(id -> !known.containsKey(id)).distinct().toList();
        if (!unknown.isEmpty()) {
            var found = register.apply(unknown);
            unknown.forEach(id -> known.put(id, found.get(id)));
        }
        var models = new LinkedHashMap<String, Register.Entry>();
        ids.stream().filter(id -> known.get(id) != null).forEach(id -> models.put(id, known.get(id)));
        return models;
    }

    /** Keep exchanged models that a client read before. Later, they need no request. */
    public void add(Collection<Register.Entry> entries) {
        entries.forEach(entry -> known.putIfAbsent(entry.model(), entry));
    }

    public Register.Entry model(String id) {
        return models(List.of(id)).get(id);
    }

    /** Add a model that is only in a commit, because an import stopped before it changed the register. */
    public void addIfUnknown(String model, Supplier<Register.Entry> entry) {
        if (model(model) == null) {
            known.put(model, entry.get());
        }
    }

    public static Link link(Register.Entry entry) {
        return new Link(NodeFactory.createURI(entry.graph()), entry.revision());
    }

    /** The links of some data. A model that arrived later than the data that needs it also becomes a link. */
    public List<Link> links(WorkingData data) {
        var links = new ArrayList<>(data.links());
        models(data.missing()).values().forEach(entry -> links.add(link(entry)));
        // A change of internal data must not make a usual result old, and an exported header must not name internal data.
        // [impl->dsn~internal-profiles~1]
        if (!isInternal.test(data.part().profile())) {
            links.removeIf(this::isInternal);
        }
        return links;
    }

    /** Test if the header of some usual data can contain links to internal data. */
    public boolean hidesLinks(WorkingData data) {
        return !isInternal.test(data.part().profile()) && (data.links().stream().anyMatch(this::isInternal) || data.missing().stream().anyMatch(id -> isHidden(data, id)));
    }

    /** Test if some data that is not internal needs an internal model. */
    // [impl->dsn~internal-profiles~1]
    public boolean isHidden(WorkingData data, String model) {
        var entry = model(model);
        return entry != null && !isInternal.test(data.part().profile()) && isInternal(link(entry));
    }

    private boolean isInternal(Link link) {
        return Part.of(link.graph()).filter(part -> isInternal.test(part.profile())).isPresent();
    }

    public List<String> unknown(WorkingData data) {
        var arrived = models(data.missing());
        return data.missing().stream().filter(id -> !arrived.containsKey(id)).toList();
    }

    /** The commits that the headers of exported models give, directly or through other exported models. */
    public Map<Node, UUID> exact(Collection<Register.Entry> models) {
        var exact = new HashMap<Node, UUID>();
        var done = new HashSet<String>();
        var next = new ArrayDeque<>(models);
        while (!next.isEmpty()) {
            var entry = next.pop();
            // The links of an imported model come from its header. Thus its commit is sufficient.
            if (entry.type() == ExchangeLog.Type.EXPORT && done.add(entry.model())) {
                for (var other : models(entry.values(form -> form.dependency())).values()) {
                    exact.putIfAbsent(link(other).graph(), other.revision());
                    next.add(other);
                }
            }
        }
        return exact;
    }

    /** The exact commits below some data. The user of the data is more important than the data. */
    public static Map<Node, UUID> exact(WorkingData data, Map<Node, UUID> fromUser) {
        if (data.indirect().isEmpty()) {
            return fromUser;
        }
        var exact = new HashMap<Node, UUID>();
        data.indirect().forEach(link -> exact.put(link.graph(), link.revision()));
        exact.putAll(fromUser);
        return exact;
    }

    public static Link exact(Link link, Map<Node, UUID> exact) {
        return new Link(link.graph(), exact.getOrDefault(link.graph(), link.revision()));
    }

    /**
     * Test if some data belongs to exactly the grids of its links, for example a diagram of more than one authority. All other boundaries and
     * common data apply to each grid.
     */
    // [impl->dsn~shared-data~1]
    public boolean isForGrids(WorkingData data) {
        return data.part().kind() == Part.Kind.COMMON && links(data).stream().anyMatch(link -> link.part().kind() == Part.Kind.GRID);
    }

    /** Test if the scenario time selects the linked data, and not the link. */
    // [impl->dsn~shared-versions~1]
    private boolean isByTime(WorkingData linked) {
        return linked.part().kind() != Part.Kind.GRID && !isForGrids(linked);
    }

    // Reports

    /**
     * The links of some data. For a boundary and for common data, the result contains the data that is current.
     *
     * @param model   the exchanged model with this content, or null
     * @param current the data that is current, by the names of the graphs
     */
    public List<Use> uses(WorkingData data, Register.Entry model, Map<Node, WorkingData> current) {
        var exact = exact(data, model == null ? Map.of() : exact(List.of(model)));
        return links(data).stream().map(link -> exact(link, exact)).map(link -> {
            var other = current.get(link.graph());
            return other != null && isByTime(other) ? new Use(other.part().model(), other.revision(), false)
                    : new Use(link.graph(), link.revision(), other != null && !other.revision().equals(link.revision()));
        }).toList();
    }

    /** Test if some data was made for an older version of other data, directly or through data between them. */
    public boolean isOutdated(WorkingData data, Register.Entry model, Map<Node, WorkingData> current) {
        return isOutdated(data, model == null ? Map.of() : exact(List.of(model)), current, new HashSet<>());
    }

    private boolean isOutdated(WorkingData data, Map<Node, UUID> fromUser, Map<Node, WorkingData> current, Set<Node> visited) {
        if (!visited.add(data.part().model())) {
            return false;
        }
        var exact = exact(data, fromUser);
        for (var link : links(data)) {
            var other = current.get(link.graph());
            if (other != null && !isByTime(other) && (!other.revision().equals(exact(link, exact).revision()) || isOutdated(other, exact, current, visited))) {
                return true;
            }
        }
        return false;
    }
}
