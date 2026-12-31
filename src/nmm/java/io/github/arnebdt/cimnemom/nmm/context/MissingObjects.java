package io.github.arnebdt.cimnemom.nmm.context;

import io.github.arnebdt.cimnemom.nmm.cache.SchemaCache;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.context.Context.Chosen;
import io.github.arnebdt.cimnemom.nmm.context.Context.Note;
import io.github.arnebdt.cimnemom.nmm.model.Part.Kind;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData.Link;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.store.ObjectReader;
import io.github.arnebdt.cimnemom.nmm.store.RemoteState;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.springframework.stereotype.Component;

/**
 * Finds the objects that a model uses, and that the valid version of a boundary or of common data does not contain. Only a model whose header
 * names a different version can have such objects.
 */
// [impl->dsn~missing-shared-objects~1]
@Component
public class MissingObjects {

    /**
     * An object that a model uses, and that the context does not contain.
     *
     * @param neededBy the name of the data that uses the object
     * @param model    the identifier of the exchanged model with this data, or null
     * @param named    the name of the data, or the identifier of the unknown model, in the header
     */
    public record Item(String object, String neededBy, String model, String named) {
    }

    /**
     * The versions that decide the answer. Their content never changes.
     *
     * @param named the named version. Its revision is null if the server does not know the model.
     * @param places the data that can contain the objects
     */
    private record Question(String dataset, Link user, Link named, List<Link> places) {
    }

    /** The property of a schema that only a link to a different object has. */
    private static final Node INVERSE = NodeFactory.createURI("http://iec.ch/TC57/1999/rdf-schema-extensions-19990926#inverseRoleName");

    private final StoreClient store;
    private final SchemaCache schemas;
    private final int maximum;
    private final Map<Question, List<String>> answers;

    MissingObjects(StoreClient store, SchemaCache schemas, NmmSettings settings) {
        this.store = store;
        this.schemas = schemas;
        this.maximum = settings.missingObjects();
        this.answers = new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<Question, List<String>> eldest) {
                return size() > settings.cache().missingObjects();
            }
        };
    }

    /**
     * Examine each note of a context. If the user cannot read all data, the service does not examine the notes whose answer is then not certain.
     *
     * @return for each model not more objects than the setting permits
     */
    public List<Item> find(String dataset, Context context) {
        var items = new ArrayList<Item>();
        for (var note : context.notes()) {
            // A hidden model can contain the object.
            if (note.used().isEmpty() || context.isLimited() && note.revision() == null) {
                continue;
            }
            var user = context.chosen().stream().filter(item -> item.data() == note.user()).findFirst().orElseThrow();
            objects(dataset, context, note).forEach(object -> items.add(new Item(object, note.user().part().model().getURI(), user.model() == null ? null : user.model().model(), note.named())));
        }
        return items;
    }

    private List<String> objects(String dataset, Context context, Note note) {
        // A boundary, common data and the same profile of a grid can define an object. All other profiles only describe it.
        var places = context.chosen().stream().filter(item -> item.data().part().kind() != Kind.GRID || item.data().part().profile().equals(note.user().part().profile())).toList();
        var question = new Question(dataset, link(note.user()), new Link(NodeFactory.createURI(note.named()), note.revision()), places.stream().map(Chosen::data).map(MissingObjects::link).toList());
        synchronized (answers) {
            var known = answers.get(question);
            if (known != null) {
                return known;
            }
        }
        var answer = note.revision() == null || !store.contains(dataset, context.commit(), note.revision()) ? unknown(dataset, context, note, places) : removed(dataset, context, note, places);
        synchronized (answers) {
            answers.put(question, answer);
        }
        return answer;
    }

    private static Link link(WorkingData data) {
        return new Link(data.part().model(), data.revision());
    }

    /** The objects of the named version that the context does not contain, and that the user of this version needs. */
    private List<String> removed(String dataset, Context context, Note note, List<Chosen> places) {
        var before = store.construct(dataset, note.revision(), "CONSTRUCT { ?s a ?t } { GRAPH <" + note.named() + "> { ?s a ?t } }").stream().map(Triple::getSubject).collect(Collectors.toSet());
        var reader = new ObjectReader(store, dataset, context.commit(), context.modelView());
        var used = reader.construct(before, "CONSTRUCT { ?o a ?o } { VALUES ?o { %s } GRAPH <" + note.user().part().file() + "> { ?s ?p ?o } }").stream().map(Triple::getSubject).collect(Collectors.toSet());
        reader.construct(used, "CONSTRUCT { ?o a ?t } { VALUES ?o { %s } " + in(places) + " }").forEach(t -> used.remove(t.getSubject()));
        return used.stream().map(Node::getURI).sorted().limit(maximum).toList();
    }

    /** Nobody can read the named version. Thus each link of its user to an object that nothing contains counts. */
    private List<String> unknown(String dataset, Context context, Note note, List<Chosen> places) {
        var links = schemas.of(new RemoteState(store, dataset, context.commit())).schemas().profiles().stream()
                .flatMap(profile -> profile.find(Node.ANY, INVERSE, Node.ANY).mapWith(Triple::getSubject).toList().stream()).distinct().toList();
        if (links.isEmpty()) {
            return List.of();
        }
        return store.construct(dataset, context.commit(), context.modelView(), "CONSTRUCT { ?o a ?o } { { SELECT DISTINCT ?o { VALUES ?p { " + ObjectReader.values(links) + " } GRAPH <" + note.user().part().file()
                        + "> { ?s ?p ?o } } } FILTER(isIRI(?o)) FILTER NOT EXISTS { " + in(places) + " } } LIMIT " + maximum)
                .stream().map(t -> t.getSubject().getURI()).sorted().toList();
    }

    private static String in(List<Chosen> places) {
        return "VALUES ?g { " + ObjectReader.values(places.stream().map(item -> item.data().part().file()).toList()) + " } GRAPH ?g { ?o a ?t }";
    }
}
