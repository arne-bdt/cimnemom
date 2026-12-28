package io.github.arnebdt.cimnemom.nmm.context;

import io.github.arnebdt.cimnemom.nmm.cache.SchemaCache;
import io.github.arnebdt.cimnemom.nmm.cache.WorkingDataCache;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.model.Part.Kind;
import io.github.arnebdt.cimnemom.nmm.model.Schemas;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.register.Dependencies;
import io.github.arnebdt.cimnemom.nmm.register.Register;
import io.github.arnebdt.cimnemom.nmm.store.RemoteState;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.apache.jena.graph.Node;
import org.springframework.stereotype.Component;

/**
 * Decides if some data is an input or the result of a calculation.
 *
 * <p>For most data, the profile is sufficient. But the topology (TP) of a grid without connectivity nodes is an input: nobody can
 * calculate it, and without it nothing has a connection. This class finds such a topology in the data.
 */
// [impl->dsn~topology-role~1]
@Component
public class Roles {

    private static final int MAX_ANSWERS = 100_000;

    /** Some versions of graphs. Their content never changes, thus an answer about them stays correct. */
    private record Versions(String dataset, List<WorkingData.Link> graphs) {

        static Versions of(String dataset, WorkingData... data) {
            return new Versions(dataset, List.of(data).stream().map(item -> new WorkingData.Link(item.part().model(), item.revision())).toList());
        }
    }

    private final StoreClient store;
    private final WorkingDataCache workingData;
    private final Register register;
    private final SchemaCache schemas;
    private final NmmSettings settings;
    /** The namespace of CIM if the answer is yes */
    private final Map<Versions, Optional<String>> answers = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Versions, Optional<String>> eldest) {
            return size() > MAX_ANSWERS;
        }
    };

    Roles(StoreClient store, WorkingDataCache workingData, Register register, SchemaCache schemas, NmmSettings settings) {
        this.store = store;
        this.workingData = workingData;
        this.register = register;
        this.schemas = schemas;
        this.settings = settings;
    }

    /** Test if a calculation makes this data. */
    public boolean isResult(String dataset, UUID commit, WorkingData data) {
        return hasResultProfile(data) && !isInput(dataset, commit, data);
    }

    /** Test if the data is an input although its profile usually contains results. */
    public boolean isInputTopology(String dataset, UUID commit, WorkingData data) {
        return hasResultProfile(data) && isInput(dataset, commit, data);
    }

    private boolean hasResultProfile(WorkingData data) {
        return data.part().kind() == Kind.GRID && settings.resultProfiles().contains(data.part().profile());
    }

    private boolean isInput(String dataset, UUID commit, WorkingData data) {
        var rule = settings.inputIf().get(data.part().profile());
        if (rule == null) {
            return false;
        }
        // A context can also contain older data. Its role depends on the equipment of its own commit.
        var current = workingData.of(dataset, commit).get(data.part().model());
        var at = current != null && current.revision().equals(data.revision()) ? commit : data.revision();
        // The equipment comes first. Thus the service does not read the topology of a grid with connectivity nodes.
        return inputs(dataset, at, data).stream().anyMatch(input -> namespaceIfOpen(dataset, at, input, rule)
                .filter(namespace -> connects(dataset, at, data, input, rule, namespace)).isPresent());
    }

    /** The inputs that some data uses, directly or through other inputs, in the content of the commit. */
    private List<WorkingData> inputs(String dataset, UUID commit, WorkingData data) {
        var all = workingData.of(dataset, commit);
        var dependencies = new Dependencies(ids -> register.models(dataset, ids), settings.internalProfiles()::contains);
        var found = new ArrayList<WorkingData>();
        var done = new HashSet<Node>();
        var next = new ArrayDeque<>(List.of(data));
        while (!next.isEmpty()) {
            for (var link : dependencies.links(next.pop())) {
                if (link.part().kind() != Kind.GRID || !done.add(link.graph())) {
                    continue;
                }
                // A deleted SSH still tells which equipment it used.
                var input = all.containsKey(link.graph()) ? all.get(link.graph()) : workingData.of(dataset, link.revision(), link.graph());
                if (input != null && !hasResultProfile(input)) {
                    next.add(input);
                    if (all.containsKey(link.graph())) {
                        found.add(input);
                    }
                }
            }
        }
        return found;
    }

    /** The namespace of CIM if some terminals of the data have no connection of their own. */
    private Optional<String> namespaceIfOpen(String dataset, UUID commit, WorkingData input, NmmSettings.InputIf rule) {
        return answer(Versions.of(dataset, input), () -> schemas.of(new RemoteState(store, dataset, commit)).schemas().list().stream()
                .filter(schema -> schema.name().equals(input.part().profile())).map(Schemas.Info::cim).findFirst()
                .filter(namespace -> exists(dataset, commit, "GRAPH <" + input.part().model().getURI() + "> { " + open(rule, namespace) + " }")));
    }

    private boolean connects(String dataset, UUID commit, WorkingData data, WorkingData input, NmmSettings.InputIf rule, String namespace) {
        return answer(Versions.of(dataset, input, data), () -> Optional.of(namespace).filter(any -> exists(dataset, commit, "GRAPH <" + input.part().model().getURI() + "> { " + open(rule, namespace)
                + " } GRAPH <" + data.part().model().getURI() + "> { ?s <" + namespace + rule.property() + "> ?node }"))).isPresent();
    }

    private static String open(NmmSettings.InputIf rule, String namespace) {
        return "?s <" + namespace + rule.of() + "> ?of FILTER NOT EXISTS { ?s <" + namespace + rule.replaces() + "> ?any }";
    }

    private boolean exists(String dataset, UUID commit, String pattern) {
        return !store.construct(dataset, commit, "CONSTRUCT { ?s a ?of } { " + pattern + " } LIMIT 1").isEmpty();
    }

    private Optional<String> answer(Versions versions, Supplier<Optional<String>> question) {
        synchronized (answers) {
            var known = answers.get(versions);
            if (known != null) {
                return known;
            }
        }
        var answer = question.get();
        synchronized (answers) {
            answers.put(versions, answer);
        }
        return answer;
    }
}
