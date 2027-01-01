package io.github.arnebdt.cimnemom.nmm.exchange;

import io.github.arnebdt.cimnemom.nmm.model.CimXml;
import io.github.arnebdt.cimnemom.nmm.model.ModelHeaders;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.SchemasTest;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.register.Register;
import io.github.arnebdt.cimnemom.store.log.MemoryEventLogs;
import io.github.arnebdt.cimnemom.store.VersionStore.NewCommit;
import io.github.arnebdt.cimnemom.store.VersionStore;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.State;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/** Imports series of full models and difference models, and compares the result with complete models for all times. */
class ImportSequenceTest {

    private static final CimXml CIM_XML = new CimXml(SchemasTest.read("cgmes-3.0"));
    private static final Commit.Info INFO = new Commit.Info("Ada", "import");
    private static final Instant START = Instant.parse("2026-01-01T00:30:00Z");

    /** The objects of a model: a number and a name. */
    private static final class Content extends TreeMap<Integer, String> {
        private Content(Map<Integer, String> other) {
            super(other);
        }
    }

    /** One time of one profile. */
    private record Item(String id, String profile, Instant time, Content content, String base, Content before) {

        /** The present way: a complete model for each time. */
        private Item complete() {
            return new Item(id, profile, time, content, null, null);
        }

        private String text() {
            var header = """
                    <md:Model.created>2026-12-24T08:00:00Z</md:Model.created><md:Model.modelingAuthoritySet>http://example.org/north</md:Model.modelingAuthoritySet>
                    <md:Model.profile>http://iec.ch/TC57/ns/CIM/%s-EU/3.0</md:Model.profile><md:Model.version>1</md:Model.version>""".formatted(profile)
                    + (time == null ? "" : "<md:Model.scenarioTime>" + time + "</md:Model.scenarioTime>");
            var body = base == null ? "<md:FullModel rdf:about=\"" + id + "\">" + header + "</md:FullModel>" + statements(content, Map.of())
                    : "<dm:DifferenceModel rdf:about=\"" + id + "\">" + header + "<md:Model.Supersedes rdf:resource=\"" + base + "\"/>"
                    + "<dm:reverseDifferences rdf:parseType=\"Statements\">" + statements(before, content) + "</dm:reverseDifferences>"
                    + "<dm:forwardDifferences rdf:parseType=\"Statements\">" + statements(content, before) + "</dm:forwardDifferences></dm:DifferenceModel>";
            return """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#" xmlns:cim="http://iec.ch/TC57/CIM100#"
                      xmlns:md="http://iec.ch/TC57/61970-552/ModelDescription/1#" xmlns:dm="http://iec.ch/TC57/61970-552/DifferenceModel/1#">%s</rdf:RDF>""".formatted(body);
        }

        private static String statements(Map<Integer, String> content, Map<Integer, String> without) {
            var text = new StringBuilder();
            content.forEach((object, name) -> {
                if (!name.equals(without.get(object))) {
                    var about = " rdf:about=\"#_" + new UUID(7, object) + "\"><cim:IdentifiedObject.name>" + name + "</cim:IdentifiedObject.name>";
                    text.append(without.containsKey(object) ? "<rdf:Description" + about + "</rdf:Description>" : "<cim:Breaker" + about + "</cim:Breaker>");
                }
            });
            return text.toString();
        }
    }

    /** A new store for each result. */
    private static final class Target {
        private final VersionStore store = new VersionStore(new MemoryEventLogs().create("test"), Clock.systemUTC());
        private final Register register = new Register.Memory();
        /** The requests to the register. */
        private int requests;

        private Importer.Plan load(List<String> texts) {
            var models = texts.stream().map(text -> CIM_XML.read(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)))).toList();
            var head = store.branches().get(Selector.MAIN);
            var state = store.state(head);
            var plan = new Importer(state, data(state), CIM_XML, reader(), Part.Target.DEFAULT, Instant.now()).plan(models);
            for (var step : plan.beside()) {
                store.commit(Selector.MAIN, head, new NewCommit(step.commit(), null, true), INFO, s -> step.changes()).orElseThrow();
            }
            store.commit(Selector.MAIN, head, new NewCommit(plan.main().commit(), null, false), INFO, s -> plan.main().changes());
            register.add("test", plan.entries());
            return plan;
        }

        private static Map<Node, WorkingData> data(State state) {
            var data = new HashMap<Node, WorkingData>();
            ModelHeaders.parts(state).forEach(part -> data.put(part.model(), WorkingData.in(state, part).orElseThrow()));
            return data;
        }

        private Importer.Reader reader() {
            return new Importer.Reader() {
                @Override
                public Graph read(UUID commit, Node graph) {
                    return store.state(commit).graph(graph);
                }

                @Override
                public Map<String, Register.Entry> models(Collection<String> ids) {
                    requests++;
                    return register.models("test", ids);
                }

                @Override
                public List<Register.Entry> exchanged(Node graph) {
                    return register.graphs("test", List.of(graph.getURI()));
                }

                @Override
                public Map<Node, WorkingData> data(UUID commit) {
                    return Target.data(store.state(commit));
                }

                @Override
                public boolean contains(UUID commit) {
                    return store.contains(Selector.DEFAULT, commit);
                }

                @Override
                public boolean contains(UUID commit, UUID older) {
                    return store.contains(new Selector(null, commit, null, null), older);
                }

                @Override
                public List<Commit> changesOf(Node graph, UUID since) {
                    return store.history(Selector.DEFAULT, commit -> commit.graphs().contains(graph.getURI()), 100);
                }
            };
        }

        /** The statements of all models. */
        private Map<Node, Set<Triple>> contents() {
            var state = store.state(Selector.DEFAULT);
            var result = new HashMap<Node, Set<Triple>>();
            ModelHeaders.parts(state).forEach(part -> result.put(part.model(), state.graph(part.model()).stream().collect(Collectors.toSet())));
            return result;
        }
    }

    /** How the import transfers a graph: its base and the two sets. */
    private static Map<Node, List<Object>> form(Changes changes) {
        var result = new HashMap<Node, List<Object>>();
        for (var name : changes.newGraphs()) {
            var created = changes.created(name).orElseThrow();
            result.put(name, Arrays.asList(created.base(), new HashSet<>(created.step().additions()), new HashSet<>(created.step().deletions())));
        }
        return result;
    }

    private static String id(int number) {
        return "urn:uuid:" + new UUID(0x4000, 0x8000000000000000L | number);
    }

    private static Content start(Random random, int size) {
        var content = new Content(Map.of());
        for (int i = 0; i < size; i++) {
            content.put(i, "n" + random.nextInt(5));
        }
        return content;
    }

    private static Content next(Random random, Content before, int changes) {
        var content = new Content(before);
        for (int i = 0; i < changes; i++) {
            int object = random.nextInt(before.size() + 3);
            if (random.nextInt(4) == 0 && content.size() > 1) {
                content.remove(object);
            } else {
                content.put(object, "n" + random.nextInt(5));
            }
        }
        return content;
    }

    /** Import the items in one request, and compare them with complete models. */
    private static Importer.Plan check(List<Item> items) {
        var changed = new Target();
        var plan = changed.load(items.stream().map(Item::text).toList());
        var complete = new Target();
        var expected = complete.load(items.stream().map(item -> item.complete().text()).toList());
        var contents = changed.contents();
        assertThat(contents.equals(complete.contents())).isTrue();
        assertThat(contents).hasSize(items.size());
        for (var item : items) {
            var graph = contents.keySet().stream().filter(name -> name.getURI().contains(item.profile().equals("Topology") ? ":TP:" : ":SSH:")
                    && (item.time() == null || name.getURI().endsWith(item.time().toString().replaceAll("[-:]", "")))).findFirst().orElseThrow();
            assertThat(contents.get(graph)).hasSize(2 * item.content().size());
        }
        assertThat(form(plan.main().changes())).isEqualTo(form(expected.main().changes()));
        return plan;
    }

    private static List<Item> series(Random random, String profile, int first, List<Instant> times, int size) {
        var items = new ArrayList<Item>();
        for (var time : times) {
            var id = id(first + items.size());
            // The sender can calculate the times in any sequence.
            var base = items.isEmpty() || random.nextInt(8) == 0 ? null : items.get(random.nextInt(3) == 0 ? random.nextInt(items.size()) : items.size() - 1);
            var content = base == null ? start(random, size) : next(random, base.content(), 1 + random.nextInt(random.nextInt(6) == 0 ? size : 3));
            if (base != null && content.equals(base.content())) {
                content.put(1000 + items.size(), "new");
            }
            items.add(new Item(id, profile, time, content, base == null ? null : base.id(), base == null ? null : base.content()));
        }
        return items;
    }

    private static List<Instant> times(Random random, int count, Duration step) {
        var times = new ArrayList<Instant>();
        for (int i = 0; times.size() < count; i++) {
            if (random.nextInt(5) > 0) {
                times.add(START.plus(step.multipliedBy(i)));
            }
        }
        return times;
    }

    // [utest->dsn~import-links~2]
    // [utest->dsn~import-differences~1]
    @Test
    void eachStructureAndSequenceGivesTheSameResult() {
        for (int seed = 0; seed < 60; seed++) {
            var random = new Random(seed);
            // Each profile has its own times.
            var hours = times(random, 1 + random.nextInt(12), Duration.ofHours(1));
            var quarters = times(random, 1 + random.nextInt(12), Duration.ofMinutes(15));
            Collections.shuffle(hours, random);
            var items = new ArrayList<>(series(random, "SteadyStateHypothesis", 0, hours, 30));
            items.addAll(series(random, "Topology", 1000, quarters, 20));
            Collections.shuffle(items, random);
            check(items);
        }
    }

    // [utest->dsn~import-differences~1]
    @Test
    void theLastTimeIsCompleteAndTheOthersReferToIt() {
        var random = new Random(1);
        for (boolean isChain : new boolean[] {true, false}) {
            var items = new ArrayList<Item>();
            for (int hour = 0; hour < 24; hour++) {
                var base = hour == 0 ? null : items.get(isChain ? hour - 1 : 0);
                var content = base == null ? start(random, 300) : new Content(base.content());
                content.put(hour, "changed");
                items.add(new Item(id(hour), "SteadyStateHypothesis", START.plus(Duration.ofHours(hour)), content, base == null ? null : base.id(), base == null ? null : base.content()));
            }
            var changes = check(items).main().changes();
            var last = NodeFactory.createURI("cgmes:model:SSH:example.org_north:20260101T233000Z");
            assertThat(changes.created(last).orElseThrow().base()).isNull();
            assertThat(form(changes)).hasSize(24);
            assertThat(form(changes).keySet()).filteredOn(name -> last.equals(changes.created(name).orElseThrow().base())).hasSize(23);
        }
    }

    // [utest->dsn~import-differences~1]
    @Test
    void aWeekWithQuartersOfAnHourIsPossible() {
        var random = new Random(2);
        var items = new ArrayList<Item>();
        var content = start(random, 60);
        for (int i = 0; i < 672; i++) {
            var before = content;
            content = new Content(before);
            content.put(i % 60, "t" + i);
            items.add(new Item(id(i), "SteadyStateHypothesis", START.plus(Duration.ofMinutes(15L * i)), content, i == 0 ? null : id(i - 1), before));
        }
        Collections.shuffle(items, random);
        var changes = check(items).main().changes();
        // The service keeps small graphs as differences from the last time.
        assertThat(form(changes).keySet()).filteredOn(name -> changes.created(name).orElseThrow().base() == null).hasSize(1);
    }

    // [utest->dsn~import-links~2]
    @Test
    void aDifferenceCanStartFromAModelOfTheServer() {
        var random = new Random(3);
        var first = new Item(id(0), "SteadyStateHypothesis", START, start(random, 50), null, null);
        var target = new Target();
        target.load(List.of(first.text()));
        var items = new ArrayList<Item>();
        for (int hour = 1; hour < 10; hour++) {
            var base = hour % 2 == 0 ? items.getLast() : first;
            items.add(new Item(id(hour), "SteadyStateHypothesis", START.plus(Duration.ofHours(hour)), next(random, base.content(), 3), base.id(), base.content()));
        }
        var texts = new ArrayList<>(items.stream().map(Item::text).toList());
        Collections.shuffle(texts, random);
        target.load(texts);
        items.add(first);
        var complete = new Target();
        complete.load(items.stream().map(item -> item.complete().text()).toList());
        assertThat(target.contents()).isEqualTo(complete.contents());
    }

    // [utest->dsn~import-differences~1]
    @Test
    void aGroupWithoutATimeHasOneCompleteModel() {
        var item = new Item(id(0), "SteadyStateHypothesis", null, start(new Random(4), 5), null, null);
        var changes = check(List.of(item)).main().changes();
        assertThat(form(changes).values()).singleElement().satisfies(form -> assertThat(form.getFirst()).isNull());
    }

    // [utest->dsn~import-links~2]
    @Test
    void twoDifferencesForTheSameWorkingDataAreAnError() {
        var random = new Random(5);
        var first = new Item(id(0), "SteadyStateHypothesis", START, start(random, 20), null, null);
        var one = new Content(first.content());
        one.put(1, "one");
        var two = new Content(first.content());
        two.put(2, "two");
        var texts = List.of(first.text(), new Item(id(1), first.profile(), START, one, first.id(), first.content()).text(),
                new Item(id(2), first.profile(), START, two, first.id(), first.content()).text());
        assertThat(catchThrowableOfType(VersionException.class, () -> new Target().load(texts))).hasMessageContaining("its changes would disappear");
        // For different times, this is usual.
        check(List.of(first, new Item(id(1), first.profile(), START.plusSeconds(3600), one, first.id(), first.content()),
                new Item(id(2), first.profile(), START.plusSeconds(7200), two, first.id(), first.content())));
    }

    private static List<List<Integer>> sequences(int count) {
        if (count == 0) {
            return List.of(List.of());
        }
        var result = new ArrayList<List<Integer>>();
        for (var others : sequences(count - 1)) {
            for (int i = 0; i < count; i++) {
                var sequence = new ArrayList<>(others);
                sequence.add(i, count - 1);
                result.add(sequence);
            }
        }
        return result;
    }

    /** Only the links tell the sequence, because all models have the same time, version and time of creation. The third model does not name the first one. */
    // [utest->dsn~model-import~5]
    @Test
    void theLinksDecideWhichModelIsTheNewest() {
        for (boolean isDifference : new boolean[] {true, false}) {
            for (boolean hasVersion : new boolean[] {true, false}) {
                var texts = new ArrayList<String>();
                var content = new Content(Map.of(0, "a"));
                for (int i = 0; i < 4; i++) {
                    var before = content;
                    content = new Content(before);
                    content.put(i + 1, "n" + i);
                    var item = new Item(id(i), "SteadyStateHypothesis", START, content, i == 0 || !isDifference ? null : id(i - 1), before);
                    var text = isDifference || i == 0 ? item.text() : item.text().replace("</md:FullModel>", "<md:Model.Supersedes rdf:resource=\"" + id(i - 1) + "\"/></md:FullModel>");
                    texts.add(hasVersion ? text : text.replace("<md:Model.version>1</md:Model.version>", ""));
                }
                for (var sequence : sequences(4)) {
                    var target = new Target();
                    var plan = target.load(sequence.stream().map(texts::get).toList());
                    assertThat(target.contents().values()).as("%s %s %s", isDifference, hasVersion, sequence).singleElement().satisfies(all -> assertThat(all).hasSize(10));
                    assertThat(plan.beside()).hasSize(3);
                    // The register contains one of the models already.
                    var second = new Target();
                    second.load(List.of(texts.getFirst()));
                    second.load(sequence.stream().map(texts::get).toList());
                    assertThat(second.contents()).isEqualTo(target.contents());
                }
            }
        }
    }

    /** The sender made the full models with an error: they supersede each other. The version then decides. */
    // [utest->dsn~model-import~5]
    @Test
    void aCircleOfFullModelsHasAResult() {
        var texts = new ArrayList<String>();
        for (int i = 0; i < 2; i++) {
            texts.add(new Item(id(i), "SteadyStateHypothesis", START, new Content(Map.of(0, "n" + i)), null, null).text().replace("version>1<", "version>" + (2 - i) + "<")
                    .replace("</md:FullModel>", "<md:Model.Supersedes rdf:resource=\"" + id(1 - i) + "\"/></md:FullModel>"));
        }
        for (var sequence : sequences(2)) {
            var target = new Target();
            target.load(sequence.stream().map(texts::get).toList());
            assertThat(target.contents().values().iterator().next()).anyMatch(triple -> triple.getObject().toString().contains("n0"));
        }
    }

    // [utest->dsn~import-differences~1]
    @Test
    void eachStepOfAChainIsTestedAgainstTheStateBeforeIt() {
        var first = new Item(id(0), "SteadyStateHypothesis", START, start(new Random(6), 20), null, null);
        var changed = new Content(first.content());
        changed.put(1, "one");
        var second = new Item(id(1), first.profile(), START.plusSeconds(3600), changed, first.id(), first.content());
        // This difference deletes the name of the first model, but the second model does not contain it.
        var third = new Content(first.content());
        third.put(1, "three");
        var wrong = new Item(id(2), first.profile(), START.plusSeconds(7200), third, second.id(), first.content());
        var added = new Content(changed);
        added.put(1, "one");
        added.put(500, "five");
        var repeated = new Item(id(3), first.profile(), START.plusSeconds(10800), added, second.id(), new Content(Map.of()));
        var error = catchThrowableOfType(VersionException.class, () -> new Target().load(List.of(wrong.text(), second.text(), first.text(), repeated.text())));
        assertThat(error.fileProblems()).extracting(VersionException.FileProblem::model).containsExactly(id(2), id(3));
        assertThat(error.fileProblems().getFirst().message()).contains("reverse differences");
        assertThat(error.fileProblems().getLast().message()).contains("forward differences");
    }

    /** A large dataset must not make the import of one file slow. */
    // [utest->dsn~model-register~3]
    @Test
    void theNumberOfRequestsToTheRegisterDoesNotDependOnTheSizeOfTheDataset() {
        var random = new Random(6);
        var requests = new ArrayList<Integer>();
        for (int size : new int[] {2, 40}) {
            var target = new Target();
            target.load(series(random, "Topology", 0, times(random, size, Duration.ofHours(1)), 5).stream().map(item -> item.complete().text()).toList());
            target.requests = 0;
            target.load(List.of(new Item(id(1000), "SteadyStateHypothesis", START, start(random, 5), null, null).text()));
            requests.add(target.requests);
        }
        assertThat(requests.getLast()).isEqualTo(requests.getFirst()).isLessThan(5);
    }
}
