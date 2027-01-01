package io.github.arnebdt.cimnemom.core.store;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ForkJoinPool;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Many random edits from old states, undos and decisions. A simple model in maps does the same. After each storage work, the complete history must be the same. */
class RandomHistoryTest {

    private static final int HOURS = 4;
    private static final List<String> PARTS = List.of("A EQ", "A SSH");

    /** The model of one part in one hour: "object property" and its value. */
    private record Slot(String part, int hour) {
    }

    private final Random random = new Random(7);
    private final UUID history = UUID.randomUUID();
    private final List<Map<Slot, Map<String, Integer>>> model = new ArrayList<>(List.of(Map.of()));
    private int conflicts;
    private int undos;

    private static Instant hour(int hour) {
        return Instant.EPOCH.plusSeconds(3600L * hour);
    }

    private static Graph graph(Map<String, Integer> values, boolean hasZeros) {
        var packer = new GraphPacker();
        values.forEach((name, value) -> packer.accept(Triple.create(NodeFactory.createURI("urn:" + name.split(" ")[0]), NodeFactory.createURI("urn:" + name.split(" ")[1]),
                NodeFactory.createLiteralDT(value + (hasZeros ? ".0" : ""), XSDDatatype.XSDfloat))));
        return packer.pack();
    }

    private static Map<String, Integer> values(Graph graph) {
        return graph.find(Node.ANY, Node.ANY, Node.ANY).toList().stream().collect(Collectors.toMap(
                triple -> triple.getSubject().getURI().substring(4) + " " + triple.getPredicate().getURI().substring(4), triple -> ((Number) triple.getObject().getLiteralValue()).intValue()));
    }

    private static Map<Slot, Map<String, Integer>> values(Store store, Entries entries) {
        var found = new HashMap<Slot, Map<String, Integer>>();
        for (int hour = 0; hour < HOURS; hour++) {
            for (var entry : entries.at(hour(hour)).all()) {
                var values = values(store.graph(entry.version()));
                if (!values.isEmpty()) {
                    found.put(new Slot(entry.part(), hour), values);
                }
            }
        }
        return found;
    }

    @Test
    void operatesLikeTheModel(@TempDir Path folder) throws Exception {
        var database = TestDatabase.create();
        for (int start = 0; start < 6; start++) {
            try (var source = database.connect(); var store = new Store(source, folder.resolve("files" + start / 2), ForkJoinPool.commonPool())) {
                assertHistory(store);
                for (int i = 0; i < 60; i++) {
                    step(store);
                }
                store.delete(store.unnamed());
                assertHistory(store);
            }
        }
        assertThat(conflicts).isGreaterThan(20);
        assertThat(undos).isGreaterThan(50);
    }

    private void assertHistory(Store store) {
        assertThat(store.newest(history).number()).isEqualTo(model.size() - 1);
        for (int number = 0; number < model.size(); number++) {
            assertThat(values(store, store.state(history, number).entries())).as("state " + number).isEqualTo(model.get(number));
        }
    }

    private void step(Store store) throws OutdatedException {
        var now = store.newest(history);
        int last = now.number();
        State base;
        Entries mine;
        Map<Slot, Map<String, Integer>> mineModel;
        if (last > 0 && random.nextInt(3) == 0) {
            int undone = last - random.nextInt(Math.min(last, 4));
            base = store.state(history, undone);
            mine = store.state(history, undone - 1).entries();
            mineModel = model.get(undone - 1);
            undos++;
        } else {
            base = store.state(history, last - random.nextInt(Math.min(last, 3) + 1));
            mineModel = new HashMap<>(model.get(base.number()));
            mine = edit(store, base.entries(), mineModel);
        }
        boolean isMine = random.nextBoolean();
        var merge = Merge.of(base.entries(), now.entries(), mine, store::graph, Map.of());
        conflicts += merge.conflicts().size();
        merge = Merge.of(base.entries(), now.entries(), mine, store::graph, merge.conflicts().stream().collect(Collectors.toMap(conflict -> conflict, conflict -> isMine)));
        assertThat(merge.conflicts()).isEmpty();
        merge.versions().parallelStream().forEach(store::write);
        store.save(now, merge.entries(), UUID.randomUUID(), "Ada", "", Store.Addition.NONE);
        model.add(merged(model.get(base.number()), model.get(last), mineModel, isMine));
        assertThat(values(store, store.newest(history).entries())).isEqualTo(model.getLast());
    }

    /** Change some values of one part from one hour to another one. */
    private Entries edit(Store store, Entries entries, Map<Slot, Map<String, Integer>> slots) {
        var part = PARTS.get(random.nextInt(PARTS.size()));
        int from = random.nextInt(HOURS);
        int until = from + 1 + random.nextInt(HOURS - from);
        var values = new TreeMap<>(slots.getOrDefault(new Slot(part, from), Map.of()));
        for (int i = random.nextInt(5); i >= 0; i--) {
            var object = "o" + random.nextInt(4);
            if (random.nextInt(4) == 0) {
                values.keySet().removeIf(name -> name.startsWith(object + " "));
            } else {
                values.put(object + " p" + random.nextInt(3), random.nextInt(4));
            }
        }
        for (int hour = from; hour < until; hour++) {
            if (values.isEmpty()) {
                slots.remove(new Slot(part, hour));
            } else {
                slots.put(new Slot(part, hour), values);
            }
        }
        if (values.isEmpty()) {
            return entries.without(part, hour(from), hour(until));
        }
        var id = UUID.randomUUID();
        store.write(new NewVersion(id, part, graph(values, random.nextBoolean()), Set.of(), entries.of(part).isEmpty() ? null : entries.of(part).getFirst().version()));
        return entries.with(new Entry(part, hour(from), hour(until), id));
    }

    private static Map<Slot, Map<String, Integer>> merged(Map<Slot, Map<String, Integer>> base, Map<Slot, Map<String, Integer>> now, Map<Slot, Map<String, Integer>> mine, boolean isMine) {
        var result = new HashMap<Slot, Map<String, Integer>>();
        for (var part : PARTS) {
            for (int hour = 0; hour < HOURS; hour++) {
                var slot = new Slot(part, hour);
                var values = new TreeMap<String, Integer>();
                for (int object = 0; object < 4; object++) {
                    var prefix = "o" + object + " ";
                    merge(object(base, slot, prefix), object(now, slot, prefix), object(mine, slot, prefix), isMine, values);
                }
                if (!values.isEmpty()) {
                    result.put(slot, values);
                }
            }
        }
        return result;
    }

    private static Map<String, Integer> object(Map<Slot, Map<String, Integer>> state, Slot slot, String prefix) {
        return state.getOrDefault(slot, Map.of()).entrySet().stream().filter(value -> value.getKey().startsWith(prefix)).collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    private static void merge(Map<String, Integer> base, Map<String, Integer> now, Map<String, Integer> mine, boolean isMine, Map<String, Integer> result) {
        if (mine.equals(base) || now.equals(mine)) {
            result.putAll(now);
        } else if (now.equals(base)) {
            result.putAll(mine);
        } else if (!base.isEmpty() && now.isEmpty() != mine.isEmpty()) {
            result.putAll(isMine ? mine : now);
        } else {
            for (int property = 0; property < 3; property++) {
                int number = property;
                var name = Stream.of(base, now, mine).flatMap(values -> values.keySet().stream()).filter(key -> key.endsWith("p" + number)).findFirst();
                name.ifPresent(key -> {
                    var old = base.get(key);
                    var saved = now.get(key);
                    var own = mine.get(key);
                    var value = Objects.equals(own, old) ? saved : Objects.equals(saved, old) || isMine ? own : saved;
                    if (value != null) {
                        result.put(key, value);
                    }
                });
            }
        }
    }
}
