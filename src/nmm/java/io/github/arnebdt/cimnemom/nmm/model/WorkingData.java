package io.github.arnebdt.cimnemom.nmm.model;

import de.soptim.opencgmes.cimxml.graph.CimHeaderForm;
import io.github.arnebdt.cimnemom.version.State;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.vocabulary.DCTerms;
import org.apache.jena.vocabulary.RDF;

/**
 * The information about working data at one commit. It is in the graph cgmes:model-info:KEY.
 *
 * <p>The subject is the name of the graph with the objects. The graph contains all properties of a header that stay the same
 * for each exchange, and the properties of this class. After an import, it also contains the received header.
 *
 * @param info      the graph with the information
 * @param authority the authority of the model, or null
 * @param start     the scenario time or the start of the period, or null
 * @param end       the end of the period, or null
 * @param revision  the commit that contains this content for the first time
 * @param links     the other working data that this data uses
 * @param indirect  data that this data uses through other data, if the links of the other data refer to a different commit
 * @param missing   the identifiers of models that this data needs and that nobody imported before
 * @param imported  the identifier of the last imported model, or null
 * @param importedVersion the version of this model, or null
 */
// [impl->dsn~working-data~3]
public record WorkingData(Part part, Graph info, CimHeaderForm form, String authority, Instant start, Instant end, UUID revision,
                   List<Link> links, List<Link> indirect, List<String> missing, String imported, String importedVersion) {

    /** Other working data, and the commit with the content that somebody used. */
    public record Link(Node graph, UUID revision) {

        public Node node() {
            return NodeFactory.createURI(graph.getURI() + "#" + revision);
        }

        /** The commit is null if a client made the link and did not give it. */
        public static Link of(Node node) {
            var parts = node.toString().split("#", 2);
            try {
                return new Link(NodeFactory.createURI(parts[0]), parts.length < 2 ? null : UUID.fromString(parts[1]));
            } catch (IllegalArgumentException e) {
                throw new VersionException(Code.INVALID, "This link to working data is not correct: " + node);
            }
        }

        public Part part() {
            return Part.of(graph).orElseThrow(() -> new VersionException(Code.INVALID, "This is not the name of working data: " + graph));
        }
    }

    public static final String NS = "https://arne-bdt.github.io/cimnemom/vocabulary#";
    public static final Node REVISION = property("revision");
    public static final Node USES = property("uses");
    public static final Node INDIRECT = property("usesIndirectly");
    public static final Node MISSING = property("needsModel");
    /** The properties with a time of the data, in the two forms of a header. */
    public static final Set<Node> TIMES = Stream.concat(Stream.of(DCTerms.temporal.asNode()), Stream.of(CimHeaderForm.values()).flatMap(form -> Stream.of(form.start(), form.end())))
            .filter(Objects::nonNull).collect(Collectors.toUnmodifiableSet());
    public static final Node IMPORTED = property("importedModel");
    public static final Node IMPORTED_VERSION = property("importedVersion");
    /** In a study, the last exchanged model of the branch in the source, if it is not the imported model. */
    // [impl->dsn~study-known-versions~2]
    public static final Node EXCHANGED_IN_SOURCE = property("exchangedInSource");
    /** Only an import changes these properties. */
    public static final Set<Node> IMPORT = Set.of(IMPORTED, IMPORTED_VERSION, EXCHANGED_IN_SOURCE);

    public static Node property(String name) {
        return NodeFactory.createURI(NS + name);
    }

    public static Node commit(UUID id) {
        return NodeFactory.createURI("urn:uuid:" + id);
    }

    /** Read the information of a part in a state. */
    public static Optional<WorkingData> in(State state, Part part) {
        return of(part, state.graph(part.info()));
    }

    public static Optional<WorkingData> of(Part part, Graph info) {
        var subject = part.model();
        var form = CimHeaderForm.of(info, subject).orElse(null);
        if (form == null) {
            return Optional.empty();
        }
        var revision = value(info, subject, REVISION);
        return Optional.of(new WorkingData(part, info, form, value(info, subject, form.identity()), time(info, subject, form.start()),
                time(info, subject, form.end()), revision == null ? null : UUID.fromString(revision.replaceFirst("^urn:uuid:", "")),
                links(info, subject, USES), links(info, subject, INDIRECT),
                values(info, subject, MISSING), value(info, subject, IMPORTED), value(info, subject, IMPORTED_VERSION)));
    }

    private static List<Link> links(Graph info, Node subject, Node property) {
        return values(info, subject, property).stream().map(node -> Link.of(NodeFactory.createURI(node))).toList();
    }

    /**
     * Make the information from the header of an imported model.
     *
     * @param header   the header. Its subject is the identifier of the model.
     * @param isExchanged false if the header is not from an exchanged model
     * @param target   what the client tells about the file, and if the dataset keeps no time of it
     */
    public static Graph create(Part part, Graph header, Node model, boolean isExchanged, Part.Target target, UUID revision, Collection<Link> links, Collection<Link> indirect,
                        Collection<String> missing) {
        var form = CimHeaderForm.of(header, model).orElseThrow();
        var info = GraphMemFactory.createDefaultGraphSameTerm();
        var subject = part.model();
        // The received header stays also. Thus the two descriptions cannot use the same blank nodes.
        var blanks = new HashMap<Node, Node>();
        // The received header keeps its time. It is not a time of the data.
        // [impl->dsn~master-data-names~2]
        var description = GraphMemFactory.createDefaultGraphSameTerm();
        header.find().filterDrop(t -> t.getSubject().equals(model) && (form.isOnlyForOneVersion(t.getPredicate()) || target.hasNoTime(part) && TIMES.contains(t.getPredicate()))).forEach(description::add);
        // A period can be in a blank node, and nobody refers to this node now.
        describe(description, model).find().forEach(t -> info.add(copy(t, model, subject, blanks)));
        if (target.authority() != null && !info.contains(subject, form.identity(), Node.ANY)) {
            info.add(subject, form.identity(), NodeFactory.createLiteralString(target.authority()));
        }
        info.add(subject, REVISION, commit(revision));
        if (isExchanged) {
            addImported(info, subject, model, header);
        }
        links.forEach(link -> info.add(subject, USES, link.node()));
        indirect.forEach(link -> info.add(subject, INDIRECT, link.node()));
        missing.forEach(id -> info.add(subject, MISSING, NodeFactory.createURI(id)));
        return info;
    }

    /** The information about some data that is exactly the content of an exchanged model, as after its import. */
    // [impl->dsn~model-import~6]
    public static Graph withImported(Graph info, Node subject, Node model, Graph header) {
        var result = GraphMemFactory.createDefaultGraphSameTerm();
        describe(info, subject).find().filterDrop(t -> IMPORT.contains(t.getPredicate())).forEach(result::add);
        addImported(result, subject, model, header);
        return result;
    }

    private static void addImported(Graph info, Node subject, Node model, Graph header) {
        header.find().forEach(info::add);
        info.add(subject, IMPORTED, model);
        header.find(model, CimHeaderForm.of(header, model).orElseThrow().version(), Node.ANY).forEach(t -> info.add(subject, IMPORTED_VERSION, t.getObject()));
    }

    /** Copy a statement to a different subject. The copy uses new blank nodes. */
    private static Triple copy(Triple triple, Node from, Node to, Map<Node, Node> blanks) {
        return Triple.create(copy(triple.getSubject(), from, to, blanks), triple.getPredicate(),
                triple.getObject().isBlank() ? copy(triple.getObject(), from, to, blanks) : triple.getObject());
    }

    private static Node copy(Node node, Node from, Node to, Map<Node, Node> blanks) {
        return node.equals(from) ? to : node.isBlank() ? blanks.computeIfAbsent(node, n -> NodeFactory.createBlankNode()) : node;
    }

    /** Make the header of a new exchanged model. It has no version, no time and no references to other models. */
    public Graph newHeader(Node model) {
        var header = GraphMemFactory.createDefaultGraphSameTerm();
        var blanks = new HashMap<Node, Node>();
        describe(info, part.model()).find().filterDrop(t -> t.getPredicate().getURI().startsWith(NS))
                .forEach(t -> header.add(copy(t, part.model(), model, blanks)));
        return header;
    }

    /** The statements about a subject and about the blank nodes that it contains. */
    public static Graph describe(Graph graph, Node subject) {
        var result = GraphMemFactory.createDefaultGraphSameTerm();
        var done = new HashSet<Node>();
        var next = new ArrayDeque<>(List.of(subject));
        while (!next.isEmpty()) {
            var node = next.pop();
            if (done.add(node)) {
                graph.find(node, Node.ANY, Node.ANY).forEach(t -> {
                    result.add(t);
                    if (t.getObject().isBlank()) {
                        next.add(t.getObject());
                    }
                });
            }
        }
        return result;
    }

    /** The received header, if the data did not change after the import. */
    public Optional<Graph> receivedHeader() {
        return isChanged() ? Optional.empty()
                : Optional.of(describe(info, NodeFactory.createURI(imported)));
    }

    /** The last exchanged model of the data in the source of a study, or null. */
    // [impl->dsn~study-known-versions~2]
    public String exchangedInSource() {
        var model = value(info, part.model(), EXCHANGED_IN_SOURCE);
        return model == null ? imported : model;
    }

    /** Test if the data has no received header, because it changed after its last import or nobody imported it. */
    public boolean isChanged() {
        return imported == null || !info.contains(NodeFactory.createURI(imported), RDF.type.asNode(), Node.ANY);
    }

    /** A dcat:Dataset is valid for a period. An md:FullModel is valid for one time. Data without a start is valid for all times. */
    public boolean hasPeriod() {
        return form.end() != null && start() != null;
    }

    private static Instant time(Graph graph, Node subject, Node property) {
        var text = property == null ? null : value(graph, subject, property);
        try {
            return text == null ? null : Part.parseTime(text);
        } catch (VersionException e) {
            throw new VersionException(Code.INVALID, "The property " + property + " of " + subject + " is not correct. " + e.getMessage());
        }
    }

    public static String value(Graph graph, Node subject, Node property) {
        var values = values(graph, subject, property);
        return values.isEmpty() ? null : values.getFirst();
    }

    public static List<String> values(Graph graph, Node subject, Node property) {
        return graph.find(subject, property, Node.ANY).mapWith(t -> text(t.getObject())).toList().stream().sorted().toList();
    }

    static String text(Node node) {
        return (node.isLiteral() ? node.getLiteralLexicalForm() : node.toString()).strip();
    }
}
