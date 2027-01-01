package io.github.arnebdt.cimnemom.core.grid;

import io.github.arnebdt.cimnemom.core.api.Part;
import io.github.arnebdt.cimnemom.core.grid.Answers.EntryAnswer;
import io.github.arnebdt.cimnemom.core.grid.Answers.ObjectAnswer;
import io.github.arnebdt.cimnemom.core.grid.Answers.ObjectList;
import io.github.arnebdt.cimnemom.core.grid.Answers.ObjectName;
import io.github.arnebdt.cimnemom.core.grid.Answers.PartAnswer;
import io.github.arnebdt.cimnemom.core.grid.Answers.PropertyAnswer;
import io.github.arnebdt.cimnemom.core.grid.Answers.PropertyName;
import io.github.arnebdt.cimnemom.core.grid.Answers.TypeCount;
import io.github.arnebdt.cimnemom.core.grid.Answers.Value;
import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.vocabulary.RDF;

/** Shows the objects of a grid at one time, with readable names. Its only knowledge about CIM is the name of an object. */
public final class GridView {

    private static final String NAME = "IdentifiedObject.name";
    private static final Node TYPE = RDF.type.asNode();

    private record Source(EntryAnswer entry, Graph graph) {
    }

    private final Map<String, Schema> schemas;
    private final List<Source> sources;
    /** The property with the name, in each version of CIM that the schemas use. */
    private final List<Node> names;

    public GridView(SavedGrid grid, Instant time) {
        var present = grid.at(time);
        schemas = present.schemas();
        sources = present.entries().stream().filter(entry -> !entry.part().authority().equals(SavedGrid.SCHEMA)).map(entry -> new Source(entry, present.graph(entry.version()))).toList();
        names = schemas.values().stream().flatMap(schema -> schema.named(NAME)).distinct().toList();
    }

    private Stream<Node> values(Node object, Node property) {
        return sources.stream().flatMap(source -> source.graph().stream(object, property, Node.ANY)).map(Triple::getObject);
    }

    public boolean contains(Node object) {
        return sources.stream().anyMatch(source -> source.graph().contains(object, Node.ANY, Node.ANY));
    }

    public ObjectName name(Node object) {
        return name(object, values(object, TYPE).filter(Node::isURI).collect(Collectors.toSet()));
    }

    private ObjectName name(Node object, Collection<Node> types) {
        var name = names.stream().flatMap(property -> values(object, property)).filter(Node::isLiteral).findFirst().map(Node::getLiteralLexicalForm).orElse(null);
        return new ObjectName(object.toString(), name, type(types).map(Schema::localName).orElse(null));
    }

    /** Some profiles name only a class above the real one, for example Equipment. The most exact class applies. */
    private Optional<Node> type(Collection<Node> types) {
        if (types.size() < 2) {
            return types.stream().findFirst();
        }
        var above = new HashSet<Node>();
        types.forEach(type -> schemas.values().forEach(schema -> schema.withParents(type).stream().filter(parent -> !parent.equals(type)).forEach(above::add)));
        return types.stream().filter(type -> !above.contains(type)).min(Comparator.comparing(Node::toString));
    }

    private Map<Node, Set<Node>> typesOfObjects() {
        var types = new HashMap<Node, Set<Node>>();
        sources.forEach(source -> source.graph().stream(Node.ANY, TYPE, Node.ANY).filter(triple -> triple.getSubject().isURI() && triple.getObject().isURI())
                .forEach(triple -> types.computeIfAbsent(triple.getSubject(), object -> new HashSet<>()).add(triple.getObject())));
        return types;
    }

    public List<TypeCount> types() {
        var counts = new TreeMap<String, Integer>();
        typesOfObjects().values().forEach(types -> type(types).ifPresent(type -> counts.merge(Schema.localName(type), 1, Integer::sum)));
        return counts.entrySet().stream().map(entry -> new TypeCount(entry.getKey(), entry.getValue())).toList();
    }

    /**
     * @param type only objects of this class, or null
     * @param text only objects with this text in the name, or null
     * @param to   only objects that refer to this object, or null
     */
    public ObjectList objects(String type, String text, Node to, int offset, int limit) {
        var part = text == null ? "" : text.toLowerCase(Locale.ROOT);
        var found = typesOfObjects().entrySet().stream().filter(entry -> to == null || sources.stream().anyMatch(source -> source.graph().contains(entry.getKey(), Node.ANY, to))).map(entry -> name(entry.getKey(), entry.getValue()))
                .filter(object -> type == null || type.equals(object.type())).filter(object -> part.isEmpty() || object.name() != null && object.name().toLowerCase(Locale.ROOT).contains(part))
                .sorted(Comparator.comparing(ObjectName::name, Comparator.nullsLast(Comparator.naturalOrder())).thenComparing(ObjectName::id)).toList();
        return new ObjectList(found.size(), found.stream().skip(offset).limit(limit).toList());
    }

    /** One object with all properties that its schema permits. */
    public ObjectAnswer object(Node object) {
        var parts = sources.stream().filter(source -> source.graph().contains(object, Node.ANY, Node.ANY)).map(source -> {
            var entry = source.entry();
            var permitted = type(source.graph(), object).map(found -> schema(entry.part()).of(found)).orElse(List.of()).stream();
            var present = source.graph().stream(object, Node.ANY, Node.ANY).map(Triple::getPredicate).filter(property -> !property.equals(TYPE))
                    .distinct().filter(property -> schema(entry.part()).find(property).isEmpty());
            var properties = Stream.concat(permitted.map(property -> answer(source.graph(), object, property.id(), property)), present.map(property -> answer(source.graph(), object, property, null)));
            return new PartAnswer(entry.part(), entry.from(), entry.until(), properties.toList());
        }).toList();
        if (parts.isEmpty()) {
            throw new NoSuchElementException(object.toString());
        }
        return new ObjectAnswer(name(object), parts);
    }

    private static Optional<Node> type(Graph graph, Node object) {
        return graph.stream(object, TYPE, Node.ANY).map(Triple::getObject).filter(Node::isURI).findFirst();
    }

    /** @param property null if the schema does not know it */
    private PropertyAnswer answer(Graph graph, Node object, Node id, Schema.Property property) {
        var kind = property == null ? Schema.Kind.TEXT : property.kind();
        return new PropertyAnswer(property(id), kind.name().toLowerCase(Locale.ROOT),
                property == null ? List.of() : property.choices().stream().map(this::value).toList(), values(graph, object, id));
    }

    private Schema schema(Part part) {
        return Optional.ofNullable(schemas.get(part.profile())).orElseThrow(() -> new Problem("no-schema", Map.of("profile", part.profile())));
    }

    public PropertyName property(Node property) {
        var known = schemas.values().stream().flatMap(schema -> schema.find(property).stream()).findFirst();
        return new PropertyName(property.toString(), Schema.localName(property), known.map(Schema.Property::about).orElse(null), known.map(Schema.Property::unit).orElse(null));
    }

    List<Value> values(Graph graph, Node object, Node property) {
        return values(graph.stream(object, property, Node.ANY));
    }

    /** The values of these statements in a fixed sequence. */
    List<Value> values(Stream<Triple> statements) {
        return statements.map(triple -> value(triple.getObject())).sorted(Comparator.comparing(Value::text)).toList();
    }

    public Value value(Node node) {
        if (node.isLiteral()) {
            return new Value(node.getLiteralLexicalForm(), null);
        }
        var name = name(node).name();
        return new Value(name != null ? name : node.isURI() ? Schema.localName(node) : "", node.toString());
    }

    /** The graph of a part at this time, or an empty graph. */
    Graph graph(Part part) {
        return source(part).map(Source::graph).orElse(Graph.emptyGraph);
    }

    private Optional<Source> source(Part part) {
        return sources.stream().filter(source -> source.entry().part().equals(part)).findFirst();
    }

    /**
     * Put the values of one property into a draft. The schema supplies the datatype.
     *
     * @param old the values that the person saw, or null
     */
    public void set(GridDraft draft, Part part, Period period, Node object, Node property, List<String> values, List<String> old) {
        var type = source(part).flatMap(source -> type(source.graph(), object)).orElseThrow(() -> new NoSuchElementException(object.toString()));
        var schema = schema(part);
        var known = schema.find(property).filter(found -> schema.permits(type, property)).orElseThrow(() -> new Problem("unknown-property", Map.of("property", property.toString())));
        if (known.isSingle() && values.size() > 1) {
            throw new Problem("only-one-value", Map.of("property", Schema.localName(property)));
        }
        values.stream().filter(text -> !isPossible(known, text)).findFirst().ifPresent(text -> {
            throw new Problem("wrong-value", Map.of("property", Schema.localName(property), "value", text));
        });
        draft.set(part, period, object, property, nodes(known, values), old == null ? null : nodes(known, old));
    }

    private static boolean isPossible(Schema.Property property, String text) {
        return property.datatype() != null ? property.datatype().isValid(text) : property.choices().isEmpty() ? text.matches("[a-z][\\w+.-]*:[^\\s<>\"{}|\\\\^`]+")
                : property.choices().stream().anyMatch(choice -> choice.getURI().equals(text));
    }

    private static List<Node> nodes(Schema.Property property, List<String> texts) {
        return texts.stream().map(text -> property.datatype() == null ? NodeFactory.createURI(text) : Schema.literal(text, property.datatype())).toList();
    }
}
