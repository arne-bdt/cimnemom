package io.github.arnebdt.cimnemom.nmm.context;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.register.Dependencies;
import io.github.arnebdt.cimnemom.nmm.register.Register;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.web.Access;
import io.github.arnebdt.cimnemom.web.ViewHeader;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFWriter;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.DatasetGraphFactory;
import org.apache.jena.vocabulary.RDF;

/**
 * The working data for one request, and the reasons for its selection.
 *
 * @param commit  the commit of the request
 * @param chosen  the selected working data. The data that others use comes first.
 * @param leftOut working data for the same authorities and time that the context does not contain
 * @param missing models that the selected data needs and that the server does not know
 * @param notes   the references to a different version of a boundary or of common data. They are not a problem.
 * @param bases   the other versions of boundaries and of common data for which somebody made the selected data
 * @param isLimited true if there is more data that the user cannot read
 */
// [impl->dsn~context-report~4]
public record Context(UUID commit, Instant scenarioTime, List<Chosen> chosen, List<LeftOut> leftOut, List<Missing> missing, List<Note> notes, List<Basis> bases, boolean isLimited) {

    /**
     * Selected working data.
     *
     * @param isNewest true if the commit of the request contains this content
     * @param isResult true if a calculation makes this data
     * @param isSubstitute true if this is the copy from the master data of a profile with times. The study has no data of its own for this time.
     * @param model    the last exchanged model with this content, or null if the data changed after the last exchange
     * @param links    the exact versions of the data that this data uses
     */
    public record Chosen(WorkingData data, boolean isNewest, boolean isResult, boolean isSubstitute, String reason, Register.Entry model, Links links) {

        /** The commit from which a client can read the content. */
        public UUID source(UUID commit) {
            return isNewest ? commit : data.revision();
        }
    }

    /**
     * @param isResult true if the data is a result that does not agree with the inputs
     * @param isNewer  true if the context contains older data of the same series, because a link refers to it
     * @param model    the last exchanged model with this content, or null
     */
    record LeftOut(WorkingData data, String reason, boolean isResult, boolean isNewer, Register.Entry model, Links links) {
    }

    /** @param isOutdated true if the data was made for an older version of other data, directly or indirectly */
    public record Links(List<Dependencies.Use> uses, boolean isOutdated) {

        public static Links of(Dependencies register, WorkingData data, Register.Entry model, Map<Node, WorkingData> current) {
            return new Links(register.uses(data, model, current), register.isOutdated(data, model, current));
        }

        public Links visible(Access access) {
            return access.isAll() ? this : new Links(uses.stream().filter(use -> access.canRead(use.graph())).toList(), isOutdated);
        }
    }

    public record Missing(WorkingData user, String model) {
    }

    /**
     * The header of some data names a different version of a boundary or of common data than the context contains.
     *
     * @param named    the name of the data, or the identifier of a model that the server does not know
     * @param revision the commit of the named data, or null for an unknown model
     * @param used     the data that is valid at the scenario time
     */
    // [impl->dsn~shared-versions~1]
    public record Note(WorkingData user, String named, UUID revision, List<WorkingData> used) {

        /** @return null if the user cannot read the data of the note */
        Note visible(Access access) {
            return !access.canRead(user.part().model()) || revision != null && !access.canRead(named) ? null
                    : new Note(user, named, revision, used.stream().filter(data -> access.canRead(data.part().model())).toList());
        }

        String text() {
            var names = used.stream().map(data -> data.part().model().getURI()).collect(Collectors.joining(", "));
            boolean isSame = used.size() == 1 && names.equals(named);
            return "The header names " + (revision == null ? "the unknown model " : "") + named + (isSame ? " with an earlier content" : "")
                    + ". The scenario time selects the version of a boundary and of common data, thus the context contains "
                    + (isSame ? "the newest content" : names.isEmpty() ? Users.HIDDEN : names) + ".";
        }
    }

    /**
     * The version of a boundary or of common data for which somebody made some data. An export can give a header with a newer version to this
     * data, but its objects stay the same. Thus this is not always the version of the note.
     *
     * @param revision the commit of the named data, or null for an unknown model
     */
    // [impl->dsn~missing-shared-objects~2]
    record Basis(WorkingData user, String named, UUID revision) {

        boolean isVisible(Access access) {
            return access.canRead(user.part().model()) && (revision == null || access.canRead(named));
        }
    }

    /** The context without the data that the user cannot read. */
    // [impl->dsn~permission-enforcement~1]
    public Context visible(Access access) {
        if (access.isAll()) {
            return this;
        }
        var readable = chosen.stream().filter(item -> access.canRead(item.data().part().model()))
                .map(item -> new Chosen(item.data(), item.isNewest(), item.isResult(), item.isSubstitute(), Users.visible(access, item.reason()), item.model(), item.links() == null ? null : item.links().visible(access))).toList();
        // The answer must be the same for a hidden grid and for a grid that does not exist.
        var known = missing.stream().filter(item -> !item.model().startsWith("cgmes:") || access.canRead(item.model())).toList();
        return new Context(commit, scenarioTime, readable,
                leftOut.stream().filter(item -> access.canRead(item.data().part().model()))
                        .map(item -> new LeftOut(item.data(), Users.visible(access, item.reason()), item.isResult(), item.isNewer(), item.model(), item.links().visible(access))).toList(),
                known.stream().filter(item -> access.canRead(item.user().part().model())).toList(),
                notes.stream().map(note -> note.visible(access)).filter(Objects::nonNull).toList(), bases.stream().filter(basis -> basis.isVisible(access)).toList(),
                readable.size() < chosen.size() || known.size() < missing.size());
    }

    /** The context without the names of internal data. A usual model contains them only if a client made a link to internal data. */
    // [impl->dsn~internal-profiles~1]
    Context withoutLinks(Dependencies dependencies) {
        return new Context(commit, scenarioTime, chosen.stream().map(item -> {
            var model = item.model() == null || !dependencies.hidesLinks(item.data()) ? item.model() : item.model().withoutLinks(id -> dependencies.isHidden(item.data(), id));
            return new Chosen(item.data(), item.isNewest(), item.isResult(), item.isSubstitute(), item.reason().replace(Users.HIDDEN, "(internal data)"), model, item.links());
        }).toList(), leftOut, missing.stream().filter(item -> !dependencies.isHidden(item.user(), item.model())).toList(), notes, bases, isLimited);
    }

    /** The short names of the profiles of all data that the context found. */
    public List<String> profiles() {
        return Stream.concat(chosen.stream().map(Chosen::data), leftOut.stream().map(LeftOut::data)).map(data -> data.part().profile()).distinct().sorted().toList();
    }

    /** The names for the store. */
    public String view() {
        return view(DatasetGraphFactory.empty());
    }

    /** @param others more graphs, which only this request contains */
    public String view(DatasetGraph others) {
        var graphs = new LinkedHashMap<String, List<ViewHeader.Part>>();
        for (var item : chosen) {
            var part = item.data().part();
            graphs.computeIfAbsent(part.modelInContext().getURI(), name -> new ArrayList<>())
                    .add(new ViewHeader.Part(part.model().getURI(), item.isNewest() ? null : item.data().revision()));
        }
        var more = information();
        others.find().forEachRemaining(more::add);
        return encode(graphs, more);
    }

    /** The names of the files without their headers. In contrast to all other names, each of them shows only one model. */
    String modelView() {
        return encode(chosen.stream().map(Chosen::data).collect(Collectors.toMap(data -> data.part().file().getURI(), data -> chosen.stream().filter(item -> item.data() == data)
                .map(item -> new ViewHeader.Part(data.part().model().getURI(), item.isNewest() ? null : data.revision())).toList())), DatasetGraphFactory.empty());
    }

    /** The names of the files. */
    List<Node> files() {
        return chosen.stream().map(item -> item.data().part().file()).toList();
    }

    /**
     * One graph for each model, with its header and its objects. Programs that expect the files of an exchange can use it.
     *
     * <p>Data that changed after its last exchange has no exchanged model. Its header gets the name of the working data and the commit.
     */
    // [impl->dsn~file-view~1]
    String fileView() {
        var graphs = new LinkedHashMap<String, List<ViewHeader.Part>>();
        var more = DatasetGraphFactory.create();
        for (var item : chosen) {
            var part = item.data().part();
            graphs.put(part.file().getURI(), List.of(new ViewHeader.Part(part.model().getURI(), item.isNewest() ? null : item.data().revision())));
            var header = item.model() != null ? item.model().headerGraph()
                    : item.data().newHeader(new WorkingData.Link(part.model(), item.data().revision()).node());
            header.find().forEach(t -> more.add(part.file(), t.getSubject(), t.getPredicate(), t.getObject()));
        }
        describe(more);
        return encode(graphs, more);
    }

    private static String encode(Map<String, List<ViewHeader.Part>> graphs, DatasetGraph more) {
        var data = new ByteArrayOutputStream();
        RDFWriter.source(more).lang(Lang.NQUADS).output(data);
        return ViewHeader.encode(new ViewHeader.Content(graphs, Part.STARTS, data.toString(StandardCharsets.UTF_8)));
    }

    /** The headers of the exchanged models, and the report. */
    public DatasetGraph information() {
        var information = DatasetGraphFactory.create();
        for (var item : chosen) {
            if (item.model() != null) {
                item.model().headerGraph().find().forEach(t -> information.add(item.data().part().headerInContext(), t.getSubject(), t.getPredicate(), t.getObject()));
            }
        }
        describe(information);
        return information;
    }

    /** The names of the graphs with objects. */
    public List<Node> models() {
        return chosen.stream().map(item -> item.data().part().modelInContext()).distinct().toList();
    }

    /** The names of all graphs. A header exists only if the data did not change after its last exchange. */
    List<Node> names() {
        var names = new ArrayList<>(models());
        chosen.stream().filter(item -> item.model() != null).map(item -> item.data().part().headerInContext()).distinct().forEach(names::add);
        return names;
    }

    /** Write the report as RDF. */
    private void describe(DatasetGraph target) {
        for (var item : chosen) {
            var data = item.data();
            describe(target.getGraph(Part.CONTEXT), data, "Selected", item.reason());
            if (item.isSubstitute()) {
                target.add(Part.CONTEXT, data.part().model(), WorkingData.property("substitute"), NodeFactory.createLiteralDT("true", XSDDatatype.XSDboolean));
            }
            item.links().uses().forEach(use -> target.add(Part.CONTEXT, data.part().model(), WorkingData.USES, use.graph()));
            if (item.model() != null) {
                target.add(Part.CONTEXT, data.part().model(), WorkingData.property("model"), item.model().node());
                if (item.model().version() != null) {
                    target.add(Part.CONTEXT, data.part().model(), WorkingData.property("version"), NodeFactory.createLiteralString(item.model().version()));
                }
            }
        }
        leftOut.forEach(item -> describe(target.getGraph(Part.CONTEXT), item.data(), "LeftOut", item.reason()));
        missing.forEach(item -> target.add(Part.CONTEXT, item.user().part().model(), WorkingData.MISSING, NodeFactory.createURI(item.model())));
        notes.forEach(note -> target.add(Part.CONTEXT, note.user().part().model(), WorkingData.property("names"), NodeFactory.createURI(note.named())));
    }

    private static void describe(Graph target, WorkingData data, String type, String reason) {
        // The two commits of the same data need two descriptions.
        var subject = type.equals("Selected") ? data.part().model() : new WorkingData.Link(data.part().model(), data.revision()).node();
        target.add(subject, RDF.type.asNode(), WorkingData.property(type));
        target.add(subject, WorkingData.property("graph"), data.part().modelInContext());
        target.add(subject, WorkingData.property("profile"), NodeFactory.createLiteralString(data.part().profile()));
        target.add(subject, WorkingData.property("reason"), NodeFactory.createLiteralString(reason));
        target.add(subject, WorkingData.REVISION, WorkingData.commit(data.revision()));
        if (data.authority() != null) {
            target.add(subject, WorkingData.property("authority"), NodeFactory.createLiteralString(data.authority()));
        }
        if (data.start() != null) {
            target.add(subject, WorkingData.property("scenarioTime"), NodeFactory.createLiteralDT(data.start().toString(), XSDDatatype.XSDdateTime));
        }
    }

    /** Stop a request that names a graph whose data is not complete. Without the error, the client gets too few rows. */
    // [impl->dsn~context-gaps~1]
    public void requireComplete(Collection<String> names) {
        for (var name : names) {
            leftOut.stream().filter(item -> item.isResult() && isName(item.data(), name)).findFirst().ifPresent(item -> {
                throw new VersionException(Code.MODEL_CONFLICT, "The context does not contain all data for the graph " + name + ". The data "
                        + item.data().part().model() + " was left out: " + item.reason() + " To use this data and its inputs, set start="
                        + item.data().part().profile() + ".");
            });
            if (!missing.isEmpty() && chosen.stream().noneMatch(item -> isName(item.data(), name)) && !name.equals(Part.CONTEXT.getURI())) {
                throw new VersionException(Code.MODEL_CONFLICT, "The context contains no data for the graph " + name + ", and the model "
                        + missing.getFirst().model() + " is missing. " + missing.getFirst().user().part().model() + " needs it. Import this model first.");
            }
        }
    }

    private static boolean isName(WorkingData data, String name) {
        return data.part().modelInContext().getURI().equals(name) || data.part().headerInContext().getURI().equals(name);
    }

    /**
     * The report for a client.
     *
     * @param notes          the references to a different version of a boundary or of common data
     * @param missingObjects objects of a different version that a model uses, and that the context does not contain
     * @param limited        true if the context has more data that the user cannot read
     */
    public record Report(UUID commit, Instant scenarioTime, List<Item> models, List<Item> leftOut, List<MissingItem> missing, List<NoteItem> notes,
                         List<MissingObjects.Item> missingObjects, boolean limited) {
    }

    /**
     * One entry of the report.
     *
     * @param graph    the name in the context
     * @param data     the name of the stored graph
     * @param revision the commit of the content
     * @param model    the identifier of the last exchanged model with this content, or null
     * @param edited   true if the data changed after its last exchange
     * @param outdated true if the data was made for an older version of other data, directly or through data between them
     * @param result   true if a calculation makes this data. Only the entries for selected data tell it.
     * @param substitute true if the data comes from the master data, because the study has no data of its own for this time
     * @param newer    true if a link hides this data and selects older data. Only the entries for data that was left out tell it.
     */
    public record Item(String graph, String data, String profile, String mas, Instant scenarioTime, UUID revision, String model, String version,
                boolean edited, boolean outdated,
                @JsonInclude(JsonInclude.Include.NON_NULL) Boolean result, @JsonInclude(JsonInclude.Include.NON_NULL) Boolean substitute,
                @JsonInclude(JsonInclude.Include.NON_NULL) Boolean newer, String reason, List<Use> uses) {
    }

    /** @param outdated true if the used data changed after this data was made */
    record Use(String data, UUID revision, boolean outdated) {
    }

    public record MissingItem(String model, String neededBy) {
    }

    /** @param used the names of the data that the context contains */
    public record NoteItem(String neededBy, String named, List<String> used, String text) {

        static NoteItem of(Note note) {
            return new NoteItem(note.user().part().model().getURI(), note.named(), note.used().stream().map(data -> data.part().model().getURI()).toList(), note.text());
        }
    }

    public Report report(List<MissingObjects.Item> missingObjects) {
        return new Report(commit, scenarioTime,
                chosen.stream().map(item -> item(item.data(), item.isResult(), item.isSubstitute() ? true : null, null, item.reason(), item.model(), item.links())).toList(),
                leftOut.stream().map(item -> item(item.data(), null, null, item.isNewer() ? true : null, item.reason(), item.model(), item.links())).toList(),
                missing.stream().map(item -> new MissingItem(item.model(), item.user().part().model().getURI())).toList(),
                notes.stream().map(NoteItem::of).toList(), missingObjects, isLimited);
    }

    public static Item item(WorkingData data, String reason, Register.Entry model, Links links) {
        return item(data, null, null, null, reason, model, links);
    }

    private static Item item(WorkingData data, Boolean isResult, Boolean isSubstitute, Boolean isNewer, String reason, Register.Entry model, Links links) {
        return new Item(data.part().modelInContext().getURI(), data.part().model().getURI(), data.part().profile(), data.authority(), data.start(),
                data.revision(), model == null ? null : model.model(), model == null ? null : model.version(), model == null, links.isOutdated(), isResult, isSubstitute, isNewer, reason,
                links.uses().stream().map(use -> new Use(use.graph().getURI(), use.revision(), use.isOutdated())).toList());
    }
}
