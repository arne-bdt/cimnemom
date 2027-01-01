package io.github.arnebdt.cimnemom.core.grid;

import io.github.arnebdt.cimnemom.core.api.Conflict;
import io.github.arnebdt.cimnemom.core.api.Difference;
import io.github.arnebdt.cimnemom.core.api.Preview;
import io.github.arnebdt.cimnemom.core.grid.Answers.CheckAnswer;
import io.github.arnebdt.cimnemom.core.grid.Answers.ConflictAnswer;
import io.github.arnebdt.cimnemom.core.grid.Answers.FindingAnswer;
import io.github.arnebdt.cimnemom.core.grid.Answers.Kind;
import io.github.arnebdt.cimnemom.core.grid.Answers.ObjectChange;
import io.github.arnebdt.cimnemom.core.grid.Answers.ObjectName;
import io.github.arnebdt.cimnemom.core.grid.Answers.PartChange;
import io.github.arnebdt.cimnemom.core.grid.Answers.PreviewAnswer;
import io.github.arnebdt.cimnemom.core.grid.Answers.PropertyChange;
import io.github.arnebdt.cimnemom.core.grid.Answers.PropertyConflict;
import io.github.arnebdt.cimnemom.core.grid.Answers.Value;
import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.vocabulary.RDF;

/** Shows a preview with readable names. */
public final class PreviewView {

    /** An object can exist only before or only after the change. */
    private record Views(GridView before, GridView after) {

        private ObjectName name(Node object) {
            return (after.contains(object) ? after : before).name(object);
        }
    }

    private final SavedGrid before;
    private final SavedGrid after;
    private final int limit;
    /** One pair for each time. */
    private final Map<Instant, Views> views = new HashMap<>();

    /** @param limit the largest number of objects for each part */
    public PreviewView(SavedGrid before, SavedGrid after, int limit) {
        this.before = before;
        this.after = after;
        this.limit = limit;
    }

    private Views views(Instant time) {
        return views.computeIfAbsent(time, moment -> new Views(new GridView(before, moment), new GridView(after, moment)));
    }

    public PreviewAnswer answer(Preview preview, Collection<String> required) {
        // All findings use the names at the first change.
        var start = preview.changes().stream().map(change -> change.period().from()).min(Comparator.naturalOrder());
        var checks = preview.findings().entrySet().stream().sorted(Map.Entry.comparingByKey()).map(check -> new CheckAnswer(check.getKey(), required.contains(check.getKey()),
                check.getValue().stream().map(finding -> new FindingAnswer(finding.code(), finding.values(), finding.objects().stream().map(object -> views(start.orElseThrow()).name(object)).toList())).toList()));
        return new PreviewAnswer(preview.changes().stream().map(this::change).toList(), preview.conflicts().stream().map(this::conflict).toList(), checks.toList());
    }

    private PartChange change(Difference difference) {
        var period = difference.period();
        int statements = difference.added().size() + difference.removed().size();
        boolean wasThere = before.at(period.from()).entries().stream().anyMatch(entry -> entry.part().equals(difference.part()));
        boolean isThere = after.at(period.from()).entries().stream().anyMatch(entry -> entry.part().equals(difference.part()));
        if (!wasThere || !isThere || difference.part().authority().equals(SavedGrid.SCHEMA)) {
            return new PartChange(difference.part(), period.from(), period.until(), kind(wasThere, isThere), statements, 0, List.of());
        }
        var objects = Stream.of(difference.added(), difference.removed()).flatMap(Graph::stream).map(Triple::getSubject).distinct().toList();
        var shown = objects.stream().limit(limit).map(object -> change(difference, object)).sorted(Comparator.comparing(change -> String.valueOf(change.object().name()))).toList();
        return new PartChange(difference.part(), period.from(), period.until(), Kind.CHANGED, statements, objects.size() - shown.size(), shown);
    }

    private static Kind kind(boolean wasThere, boolean isThere) {
        return wasThere && isThere ? Kind.CHANGED : isThere ? Kind.NEW : Kind.DELETED;
    }

    private ObjectChange change(Difference difference, Node object) {
        var view = views(difference.period().from());
        var old = view.before().graph(difference.part());
        var present = view.after().graph(difference.part());
        var properties = Stream.of(difference.added(), difference.removed()).flatMap(graph -> properties(graph.stream(object, Node.ANY, Node.ANY))).distinct().sorted(Comparator.comparing(Node::toString))
                .map(property -> new PropertyChange(view.after().property(property), view.before().values(old, object, property), view.after().values(present, object, property)));
        return new ObjectChange(view.name(object), kind(old.contains(object, Node.ANY, Node.ANY), present.contains(object, Node.ANY, Node.ANY)), properties.toList());
    }

    private static Stream<Node> properties(Stream<Triple> statements) {
        return statements.map(Triple::getPredicate).filter(property -> !property.equals(RDF.type.asNode()));
    }

    private ConflictAnswer conflict(Conflict conflict) {
        var period = conflict.period();
        var view = views(period.from());
        var properties = conflict.property() != null ? Stream.of(conflict.property())
                : Stream.of(conflict.before(), conflict.saved(), conflict.mine()).flatMap(Set::stream).filter(triple -> triple.getSubject().equals(conflict.object())).map(Triple::getPredicate)
                        .filter(property -> !property.equals(RDF.type.asNode())).distinct().sorted(Comparator.comparing(Node::toString));
        var all = properties.map(property -> new PropertyConflict(view.after().property(property), values(view, conflict, conflict.before(), property),
                values(view, conflict, conflict.saved(), property), values(view, conflict, conflict.mine(), property))).toList();
        var savedBy = all.stream().map(one -> before.at(period.from()).lastChange(conflict.object(), NodeFactory.createURI(one.property().id())).orElse(null))
                .filter(Objects::nonNull).max(Comparator.comparing(change -> change.at())).orElse(null);
        return new ConflictAnswer(conflict.part(), period.from(), period.until(), view.name(conflict.object()), savedBy, all);
    }

    private static List<Value> values(Views view, Conflict conflict, Set<Triple> statements, Node property) {
        return view.after().values(statements.stream().filter(triple -> triple.getSubject().equals(conflict.object()) && triple.getPredicate().equals(property)).collect(Collectors.toSet()).stream());
    }
}
