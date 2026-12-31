package io.github.arnebdt.cimnemom.nmm.workflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.nmm.access.DatasetType;
import io.github.arnebdt.cimnemom.nmm.config.EngineLimits;
import io.github.arnebdt.cimnemom.nmm.config.TestSettings;
import io.github.arnebdt.cimnemom.nmm.workflow.Definition.Problem;
import io.github.arnebdt.cimnemom.nmm.workflow.Definition.ProblemsException;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

// [utest->dsn~workflow-definitions~4]
class DefinitionTest {

    private static final EngineLimits LIMITS = TestSettings.with(Map.of()).engine();
    private static final Set<String> MODULES = Set.of("powsybl", "cgmes", "solution");
    private static final String CORRECT = """
            {"format":1,"name":"w","title":"T","appliesTo":"STUDY","triggers":[{"type":"MANUAL"}],"inputs":[{"name":"set","title":"Set","type":"TEXT"}],
             "steps":[{"id":"a","title":"A","task":"service/VALIDATE","parameters":{"ruleSet":"x"}},
                      {"id":"b","title":"B","task":"powsybl/POWER_FLOW","after":[{"step":"a","on":["done"]}],"attempts":2,"pause":"PT0S"}],"end":{"done":"D"}}""";

    static JsonNode json(String text) {
        return JsonMapper.shared().readTree(text);
    }

    static List<Problem> problems(String text) {
        try {
            Definition.of(json(text), MODULES, LIMITS);
            return List.of();
        } catch (ProblemsException e) {
            return e.problems();
        }
    }

    /** The form of a client shows only what a task uses. The examination must agree for each task, type and member. */
    // [utest->dsn~workflow-examination~1]
    @Test
    void theOptionsAgreeWithTheExamination() {
        var values = Map.of("authorities", "[\"x\"]", "resultAuthority", "\"x\"", "require", "\"ONE\"", "parameters", "{\"ruleSet\":\"x\"}", "status", "{\"done\":\"D\"}",
                "answers", "[{\"name\":\"yes\",\"title\":\"Yes\"}]");
        var options = Definition.options(LIMITS, List.of(json(CHECK), json("5"), json("{\"steps\":[1,{\"task\":1,\"answers\":[]},{\"task\":\"cgmes/CHECK\",\"answers\":[]}]}")));
        assertThat(options.tasks()).extracting(Definition.TaskType::name)
                .containsExactly("service/COPY", "service/VALIDATE", "MODULE/POWER_FLOW", "MODULE/OUTAGES", "MODULE/CAPACITY", "MODULE/CHECK");
        for (var task : options.tasks()) {
            var name = task.name().replace("MODULE", "powsybl");
            // The members that the examination needs for a correct step
            var needed = name.equals("service/VALIDATE") ? List.of("parameters") : name.endsWith("/CHECK") ? List.of("answers") : List.<String>of();
            var triggers = name.equals("service/COPY") ? "[{\"type\":\"NEW_STUDY\"}]" : "[{\"type\":\"MANUAL\"}]";
            for (var type : DatasetType.values()) {
                for (var member : values.keySet()) {
                    var members = Stream.concat(needed.stream(), Stream.of(member)).distinct().map(item -> ",\"" + item + "\":" + values.get(item)).collect(Collectors.joining());
                    var text = "{\"format\":1,\"name\":\"w\",\"title\":\"T\",\"appliesTo\":\"" + type + "\",\"triggers\":" + triggers + ",\"steps\":[{\"id\":\"a\",\"title\":\"A\",\"task\":\"" + name + "\""
                            + members + "}]}";
                    assertThat(problems(text).isEmpty()).as(text).isEqualTo(task.types().contains(type) && task.members().contains(member));
                }
            }
        }
        assertThat(List.of(options.attempts(), options.pause(), options.timeLimit(), options.runTimeLimit()))
                .isEqualTo(List.of(1, Duration.ofSeconds(10), Duration.ofHours(1), Duration.ofHours(24)));
        // The description of a module does not contain its answers. The first workflow with the check supplies them, and an incorrect file changes nothing.
        assertThat(options.answers()).isEqualTo(Map.of("cgmes/CHECK", json(CHECK).at("/steps/0/answers")));
        // The operator can permit less than the usual time.
        var small = TestSettings.with(Map.of("nmm.engine.longest-time", "30m")).engine();
        assertThat(Definition.options(small, List.of()).timeLimit()).isEqualTo(Duration.ofMinutes(30));
    }

    /** Error 6 of the prototype: a new rule rejected all definitions. */
    @Test
    void theExamplesAreCorrect() throws IOException {
        for (var name : List.of("prepare-study", "check-master-data")) {
            assertThat(problems(Files.readString(Path.of("src/ui/examples", name + ".json")))).as(name).isEmpty();
        }
        assertThat(problems(Files.readString(Path.of("src/nmm/resources/workflows/basic-study.json")))).isEmpty();
        var design = Files.readString(Path.of("docs/design/workflows.md"));
        int start = design.indexOf("```json") + 7;
        assertThat(problems(design.substring(start, design.indexOf("```", start)))).isEmpty();
        assertThat(problems(CORRECT)).isEmpty();
        var read = Definition.of(CORRECT);
        assertThat(read.steps().get(1).pause()).isZero();
        assertThat(read.steps().get(0).timeLimit()).isEqualTo(Duration.ofHours(1));
        assertThat(read.timeLimit()).isEqualTo(Duration.ofHours(24));
        assertThat(Definition.of(read.json().toString())).isEqualTo(read);
    }

    /** Stored definitions and files of users can contain the words from before the change of the name. */
    // [utest->dsn~study-names~1]
    @Test
    void theOldWordsStayReadable() {
        var present = "{\"format\":1,\"name\":\"w\",\"title\":\"My SCENARIO\",\"appliesTo\":\"STUDY\",\"triggers\":[{\"type\":\"MANUAL\"},{\"type\":\"NEW_STUDY\"}],"
                + "\"steps\":[{\"id\":\"c\",\"title\":\"C\",\"task\":\"service/COPY\"}]}";
        var old = present.replace("\"STUDY\"", "\"SCENARIO\"").replace("NEW_STUDY", "NEW_SCENARIO");
        assertThat(problems(old)).isEmpty();
        assertThat(Definition.of(old)).isEqualTo(Definition.of(present));
        // The page shows the present words in the same sequence, and the text of the user stays.
        assertThat(Definition.of(old).json()).hasToString(present);
        assertThat(problems("5")).hasSize(1);
        assertThat(problems(old.replace("[{\"type\":\"MANUAL\"},{\"type\":\"NEW_SCENARIO\"}]", "5"))).isNotEmpty();
    }

    /** Errors 5 and 7 of the prototype. The columns are: a part of the correct text, its replacement, the step, and a part of the message. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '\'', nullValues = "-", value = {
            "\"format\":1 | \"format\":2 | - | format",
            "\"format\":1 | \"format\":1.0 | - | format",
            "\"format\":1, | \"format\":1,\"script\":\"x\", | - | script",
            "\"name\":\"w\" | \"name\":\"W x\" | - | name",
            "\"title\":\"T\" | \"title\":null | - | title",
            "\"title\":\"T\" | \"title\":\"a\\u0000b\" | - | cannot store",
            "\"STUDY\" | \"study\" | - | appliesTo",
            "\"STUDY\" | null | - | appliesTo",
            "[{\"type\":\"MANUAL\"}] | [] | - | trigger",
            "[{\"type\":\"MANUAL\"}] | [null] | - | trigger",
            "[{\"type\":\"MANUAL\"}] | [{\"type\":\"MANUAL\"},{\"type\":\"NEW_STUDY\"}] | - | belong together",
            "\"type\":\"TEXT\" | \"type\":\"TEXT\",\"default\":5 | - | default",
            "\"name\":\"set\" | \"name\":\"\" | - | input",
            "\"title\":\"A\", | '' | a | title",
            "\"title\":\"A\" | \"title\":\"A\",\"url\":\"http://x\" | a | url",
            "\"id\":\"b\" | \"id\":\"a\" | a | two times",
            "\"id\":\"b\" | \"id\":5 | number 2 | identifier",
            "service/VALIDATE | service/EXECUTE | a | does not exist",
            "service/VALIDATE | service/COPY | a | parameters",
            "powsybl/POWER_FLOW | sparlectra/POWER_FLOW | b | configuration",
            "powsybl/POWER_FLOW | powsybl/POWER_FLOW/x | b | does not exist",
            "powsybl/POWER_FLOW | person/POWER_FLOW | b | does not exist",
            "\"type\":\"TEXT\" | \"type\":\"STRING\" | - | type of the input set",
            "\"type\":\"TEXT\" | \"default\":\"x\" | - | type of the input set",
            "{\"ruleSet\":\"x\"} | {} | a | ruleSet",
            "{\"ruleSet\":\"x\"} | {\"ruleSet\":null} | a | value",
            "{\"ruleSet\":\"x\"} | {\"ruleSet\":{\"input\":\"none\"}} | a | none",
            "{\"ruleSet\":\"x\"} | {\"ruleSet\":{\"input\":\"set\",\"or\":1}} | a | constant",
            "{\"ruleSet\":\"x\"} | [] | a | object",
            "\"step\":\"a\" | \"step\":\"c\" | b | \"c\"",
            "\"step\":\"a\" | \"step\":\"b\" | b | loop",
            "[\"done\"] | [] | b | value",
            "[\"done\"] | [\"other\"] | b | done",
            "[{\"step\":\"a\",\"on\":[\"done\"]}] | [null] | b | object",
            "\"attempts\":2 | \"attempts\":0 | b | attempts",
            "\"attempts\":2 | \"attempts\":99999999999999999999 | b | attempts",
            "\"attempts\":2 | \"attempts\":1e999 | - | cannot store",
            "\"attempts\":2 | \"attempts\":2,\"require\":\"SOME\" | b | require",
            "\"attempts\":2 | \"attempts\":2,\"authorities\":[] | b | authorities",
            "\"attempts\":2 | \"attempts\":2,\"resultAuthority\":[\"a\"] | b | resultAuthority",
            "\"PT0S\" | \"PT-1S\" | b | pause",
            "\"PT0S\" | \"PT999999999999H\" | b | pause",
            "\"PT0S\" | \"PT99999999999999999999H\" | b | pause",
            "\"PT0S\" | 5 | b | pause",
            "\"pause\":\"PT0S\" | \"timeLimit\":\"PT0S\" | b | timeLimit",
            "\"pause\":\"PT0S\" | \"timeLimit\":\"P2D\" | b | timeLimit",
            "{\"done\":\"D\"} | {\"ended\":\"D\"} | - | ended",
            "{\"done\":\"D\"} | {\"done\":null} | - | done"})
    void eachIncorrectDefinitionHasAProblemWithItsStep(String part, String replacement, String step, String message) {
        assertThat(CORRECT).contains(part);
        assertThat(problems(CORRECT.replace(part, replacement))).anySatisfy(problem -> {
            assertThat(problem.step()).isEqualTo(step);
            assertThat(problem.text()).contains(message);
        });
    }

    /** An input with an unknown type is one problem. The steps that use it have no second one. */
    @Test
    void anUnknownTypeOfAnInputIsOneProblem() {
        var used = CORRECT.replace("\"ruleSet\":\"x\"", "\"ruleSet\":{\"input\":\"set\"}").replace("\"attempts\":2", "\"resultAuthority\":{\"input\":\"set\"}");
        assertThat(problems(used)).isEmpty();
        assertThat(problems(used.replace("\"TEXT\"", "\"STRING\""))).singleElement().satisfies(problem -> assertThat(problem.text()).contains("type of the input set"));
        assertThat(problems(used.replace("\"TEXT\"", "\"NUMBER\""))).hasSize(2);
    }

    /** Change random parts of correct definitions. Each result is correct, or it has problems. There is never a different error. */
    @Test
    void aRandomChangeGivesOnlyProblems() throws IOException {
        var correct = List.of(CORRECT, CHECK, Files.readString(Path.of("src/nmm/resources/workflows/basic-study.json")));
        var values = List.of("null", "5", "-1", "true", "\"\"", "\"x\"", "\"STRING\"", "[]", "{}", "[null]", "{\"input\":\"set\"}", "\"done\"", "\"service/COPY\"");
        long seed = System.nanoTime();
        var random = new java.util.Random(seed);
        for (int i = 0; i < 20_000; i++) {
            var json = json(correct.get(random.nextInt(correct.size())));
            for (int change = random.nextInt(3); change >= 0; change--) {
                change(json, random, json(values.get(random.nextInt(values.size()))));
            }
            try {
                Definition.of(json, MODULES, LIMITS);
            } catch (ProblemsException e) {
                assertThat(e.problems()).isNotEmpty();
            } catch (RuntimeException e) {
                throw new AssertionError("Start value " + seed + ", definition " + json, e);
            }
        }
    }

    private static void change(JsonNode json, java.util.Random random, JsonNode value) {
        var places = new java.util.ArrayList<Runnable>();
        collect(json, places, value, random.nextBoolean());
        if (!places.isEmpty()) {
            places.get(random.nextInt(places.size())).run();
        }
    }

    private static void collect(JsonNode node, List<Runnable> places, JsonNode value, boolean isRemoval) {
        if (node instanceof tools.jackson.databind.node.ObjectNode object) {
            object.propertyNames().forEach(name -> places.add(() -> {
                if (isRemoval) {
                    object.remove(name);
                } else {
                    object.set(name, value);
                }
            }));
        } else if (node instanceof tools.jackson.databind.node.ArrayNode array) {
            IntStream.range(0, array.size()).forEach(i -> places.add(() -> {
                if (isRemoval) {
                    array.remove(i);
                } else {
                    array.set(i, value);
                }
            }));
        }
        node.valueStream().forEach(item -> collect(item, places, value, isRemoval));
    }

    /** An error of the program about one definition must not hide the others in the list. */
    // [utest->dsn~supplied-workflows~1]
    @Test
    void anErrorOfTheProgramIsAProblemOfOneDefinition() {
        var read = Definition.of(CORRECT);
        assertThat(Definitions.withoutErrors("w", () -> read)).isSameAs(read);
        assertThatThrownBy(() -> Definitions.withoutErrors("w", () -> {
            throw new IllegalStateException("x");
        })).isInstanceOfSatisfying(ProblemsException.class, e -> assertThat(e.problems()).containsExactly(new Problem(null, "The service cannot examine this definition. See its log.")));
        var own = new ProblemsException(List.of(new Problem("a", "x")));
        assertThatThrownBy(() -> Definitions.withoutErrors("w", () -> {
            throw own;
        })).isSameAs(own);
    }

    private static final String CHECK = """
            {"format":1,"name":"w","title":"T","appliesTo":"STUDY","triggers":[{"type":"MANUAL"}],
             "steps":[{"id":"a","title":"A","task":"cgmes/CHECK","authorities":["x"],"parameters":{"p":1},"answers":[{"name":"cgmes-3.0","title":"New"},{"name":"b","title":"B","remark":true}]},
                      {"id":"b","title":"B","task":"powsybl/POWER_FLOW","after":[{"step":"a","on":["b","failed"]}]}]}""";

    // [utest->dsn~workflow-checks~1]
    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '\'', nullValues = "-", value = {
            "[\"b\",\"failed\"] | [\"c\"] | b | has no answer \"c\"",
            "[\"b\",\"failed\"] | [5] | b | names of answers",
            "\"name\":\"b\" | \"name\":\"c\" | b | has no answer \"b\"",
            "\"name\":\"b\" | \"name\":\"cgmes-3.0\" | a | two times",
            "\"name\":\"b\" | \"name\":\"done\" | a | different meaning",
            "\"name\":\"b\" | \"name\":\"failed\" | a | different meaning",
            "\"name\":\"b\" | \"name\":\"B\" | a | small letter",
            "\"name\":\"b\", | '' | a | name",
            "\"title\":\"New\" | \"title\":5 | a | title",
            "\"remark\":true | \"remark\":1 | a | remark",
            "\"remark\":true | \"color\":1 | a | color",
            "\"parameters\":{\"p\":1} | \"status\":{\"done\":\"x\"} | a | status",
            "\"parameters\":{\"p\":1} | \"resultAuthority\":\"x\" | a | resultAuthority",
            "\"parameters\":{\"p\":1} | \"require\":\"ONE\" | a | calculation",
            "powsybl/POWER_FLOW | cgmes/CHECK | b | minimum of one answer",
            "cgmes/CHECK | powsybl/OUTAGES | a | only a task with the function CHECK",
            "\"STUDY\" | \"MASTER_DATA\" | a | only for a study"})
    void anIncorrectCheckHasAProblemWithItsStep(String part, String replacement, String step, String message) {
        assertThat(problems(CHECK)).isEmpty();
        assertThat(CHECK).contains(part);
        assertThat(problems(CHECK.replace(part, replacement))).anySatisfy(problem -> {
            assertThat(problem.step()).isEqualTo(step);
            assertThat(problem.text()).containsIgnoringCase(message);
        });
    }

    /** A form marks the field with the incorrect value. Thus each problem names its place, and a client does not read it from the text. */
    // [utest->dsn~workflow-examination~1]
    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '\'', nullValues = "-", value = {
            "\"title\":\"T\" | \"title\":\"\" | - | title",
            "\"name\":\"w\" | \"name\":\"W\" | - | name",
            "[{\"type\":\"MANUAL\"}] | [] | - | triggers",
            "{\"type\":\"MANUAL\"} | {\"type\":\"MANUAL\"},{\"type\":\"X\"} | - | triggers/1/type",
            "\"end\":{\"done\":\"D\"} | \"end\":{\"done\":\"\"} | - | end/done",
            "\"end\":{\"done\":\"D\"} | \"timeLimit\":\"soon\" | - | timeLimit",
            "\"type\":\"TEXT\"} | \"type\":\"TEXT\"},{\"name\":\"b\",\"title\":\"\",\"type\":\"TEXT\"} | - | inputs/1/title",
            "\"ruleSet\":\"x\" | \"ruleSet\":1 | a | parameters/ruleSet",
            "\"title\":\"B\" | \"title\":\"B\",\"parameters\":{\"p\":null} | b | parameters/p",
            "\"id\":\"b\" | \"id\":\"B\" | B | id",
            "\"title\":\"B\" | \"title\":\"\" | b | title",
            "powsybl/POWER_FLOW | none/POWER_FLOW | b | task",
            "\"attempts\":2 | \"attempts\":0 | b | attempts",
            "\"pause\":\"PT0S\" | \"pause\":\"soon\" | b | pause",
            "\"attempts\":2 | \"resultAuthority\":1 | b | resultAuthority",
            "\"attempts\":2 | \"require\":\"X\" | b | require",
            "\"attempts\":2 | \"status\":{\"failed\":\"\"} | b | status/failed",
            "\"attempts\":2 | \"own\":1 | b | own",
            "[{\"step\":\"a\",\"on\":[\"done\"]}] | [5,{\"step\":\"a\",\"on\":[\"x\"]}] | b | after/0;after/1/on",
            "[{\"step\":\"a\",\"on\":[\"done\"]}] | [{\"step\":\"a\"},{\"step\":\"c\",\"on\":[]}] | b | after/1/on;after/1/step",
            "[{\"step\":\"a\",\"on\":[\"done\"]}] | [{\"step\":\"b\"}] | b | after",
            "powsybl/POWER_FLOW | cgmes/CHECK | b | answers"})
    void eachProblemNamesItsValue(String part, String replacement, String step, String members) {
        assertThat(CORRECT).contains(part);
        assertThat(problems(CORRECT.replace(part, replacement))).allSatisfy(problem -> assertThat(problem.step()).isEqualTo(step))
                .extracting(Problem::member).containsExactly(members.split(";"));
    }

    // [utest->dsn~workflow-examination~1]
    @Test
    void aProblemOfAnAnswerNamesItsPlace() {
        assertThat(problems(CHECK.replace("\"name\":\"b\"", "\"name\":\"B\"").replace("\"title\":\"New\"", "\"title\":\"\"").replace("[\"b\",\"failed\"]", "[\"done\"]")))
                .extracting(Problem::member).containsExactly("answers/0/title", "answers/1/name");
        // A problem of the complete definition has no place.
        assertThat(problems("[]")).extracting(Problem::member).containsOnlyNulls();
    }

    // [utest->dsn~workflow-checks~1]
    @Test
    void anAnswerHasATitle() {
        var steps = Definition.of(CHECK).steps();
        assertThat(steps.getFirst().answers()).containsExactly(new Definition.Answer("cgmes-3.0", "New", false), new Definition.Answer("b", "B", true));
        assertThat(steps.getFirst().answer(ProgressTest.answer("b")).title()).isEqualTo("B");
        assertThat(steps.getFirst().answer(ProgressTest.answer("c"))).isNull();
        assertThat(steps.getFirst().answer(null)).isNull();
        assertThat(steps.getLast().answers()).isEmpty();
    }

    @Test
    void theProblemsAreTogether() {
        assertThat(problems(CORRECT.replace("\"title\":\"T\"", "\"title\":1").replace("\"title\":\"A\"", "\"title\":1").replace("\"attempts\":2", "\"attempts\":11"))).hasSize(3);
        assertThat(problems("[]")).hasSize(1);
        assertThat(problems("null")).hasSize(1);
        assertThat(problems("{}")).hasSizeGreaterThan(3);
        assertThat(problems(CORRECT.replace("\"T\"", "\"" + "x".repeat(300_000) + "\""))).hasSize(1);
        assertThat(problems(CORRECT.replaceAll("(?s)\\[\\{\"id\".*}],\"end\"", "[" + "null,".repeat(50) + "null],\"end\""))).anyMatch(problem -> problem.text().contains("50 steps"));
    }

    // [utest->dsn~workflow-types~3]
    /** A small definition must not make a large answer. */
    // [utest->dsn~workflow-definitions~4]
    @Test
    void theNumberOfProblemsHasALimit() {
        var unknown = IntStream.range(0, 5000).mapToObj(i -> "\"x" + i + "\":1").collect(Collectors.joining(","));
        var problems = problems(CORRECT.replace("\"format\":1,", "\"format\":1," + unknown + ","));
        assertThat(problems).hasSize(101);
        assertThat(problems.getLast().text()).contains("more problems");

        var after = IntStream.range(0, 5000).mapToObj(i -> "{\"step\":\"x\"}").collect(Collectors.joining(","));
        assertThat(problems(CORRECT.replace("[{\"step\":\"a\",\"on\":[\"done\"]}]", "[" + after + "]"))).hasSizeLessThan(5).anyMatch(problem -> problem.text().contains("more entries"));

        var inputs = IntStream.range(0, 51).mapToObj(i -> "{\"name\":\"i" + i + "\",\"title\":\"I\",\"type\":\"TEXT\"}").collect(Collectors.joining(","));
        assertThat(problems(CORRECT.replace("{\"name\":\"set\",\"title\":\"Set\",\"type\":\"TEXT\"}", inputs))).extracting(Problem::text).containsExactly("A workflow has a maximum of 50 inputs. An administrator can increase the setting nmm.engine.max-inputs.");
        // A run keeps its definition after a change of the limits.
        assertThat(Definition.of(CORRECT.replace("{\"name\":\"set\",\"title\":\"Set\",\"type\":\"TEXT\"}", "")).inputs()).isEmpty();
    }

    /** An operator can decrease a limit. Then a run continues, but nobody can save such a definition. */
    // [utest->dsn~capability-limits~1]
    @Test
    void theLimitsApplyOnlyToNewDefinitions() {
        var limits = TestSettings.with(Map.of("nmm.engine.max-steps", "1", "nmm.engine.max-inputs", "1", "nmm.engine.max-attempts", "1", "nmm.engine.longest-time", "30m", "nmm.engine.max-size", "600B")).engine();
        var small = CORRECT.replaceAll("(?s),\\s*\\{\"id\":\"b\".*}],\"end\"", "],\"end\"");
        var read = Definition.of(json(small), MODULES, limits);
        assertThat(read.steps().getFirst().timeLimit()).isEqualTo(Duration.ofMinutes(30)).isEqualTo(read.timeLimit());
        assertThat(rejected(CORRECT, limits)).containsExactly("A workflow has a maximum of 1 steps. An administrator can increase the setting nmm.engine.max-steps.");
        assertThat(rejected(small.replace("\"task\"", "\"attempts\":2,\"timeLimit\":\"PT31M\",\"task\""), limits)).hasSize(2)
                .anyMatch(text -> text.contains("from 1 to 1.") && text.contains("nmm.engine.max-attempts")).anyMatch(text -> text.contains("PT30M") && text.contains("nmm.engine.longest-time"));
        assertThat(rejected(CORRECT.replace("\"T\"", "\"" + "x".repeat(300) + "\""), limits)).singleElement().asString().contains("larger than 600 bytes", "nmm.engine.max-size");
        assertThat(Definition.of(CORRECT).steps()).hasSize(2);
        assertThat(Definition.of(CORRECT.replace("\"attempts\":2", "\"attempts\":20,\"timeLimit\":\"PT48H\"")).steps().get(1).timeLimit()).isEqualTo(Duration.ofHours(48));
    }

    private static List<String> rejected(String text, EngineLimits limits) {
        try {
            Definition.of(json(text), MODULES, limits);
            return List.of();
        } catch (ProblemsException e) {
            return e.problems().stream().map(Problem::text).toList();
        }
    }

    @Test
    void aCalculationNeedsAStudy() {
        assertThat(problems(CORRECT.replace("STUDY", "MASTER_DATA"))).singleElement().satisfies(problem -> {
            assertThat(problem.step()).isEqualTo("b");
            assertThat(problem.text()).contains("Make a study");
        });
        var copy = """
                {"format":1,"name":"w","title":"T","appliesTo":"%s","triggers":[%s],"steps":[%s]}""";
        var first = "{\"id\":\"c\",\"title\":\"C\",\"task\":\"service/COPY\"}";
        var rules = "{\"id\":\"a\",\"title\":\"A\",\"task\":\"service/VALIDATE\",\"parameters\":{\"ruleSet\":\"x\"}%s}";
        var trigger = "{\"type\":\"NEW_STUDY\"}";
        assertThat(problems(copy.formatted("STUDY", trigger, first))).isEmpty();
        assertThat(problems(copy.formatted("MASTER_DATA", trigger, first))).extracting(Problem::step).containsExactlyInAnyOrder("c", null);
        assertThat(problems(copy.formatted("STUDY", "{\"type\":\"MANUAL\"}", first))).hasSize(1);
        assertThat(problems(copy.formatted("STUDY", trigger, first + "," + rules.formatted("")))).extracting(Problem::step).containsExactly("a");
        assertThat(problems(copy.formatted("STUDY", trigger, first + "," + rules.formatted(",\"after\":[{\"step\":\"c\",\"on\":[\"failed\"]}]")))).extracting(Problem::step).containsExactly("a");
        assertThat(problems(copy.formatted("STUDY", trigger, rules.formatted("") + "," + first))).extracting(Problem::step).contains("c");
    }

    @Test
    void examinesTheInputs() {
        var definition = Definition.of(json(CORRECT.replace("\"type\":\"TEXT\"}", "\"type\":\"TEXT\"},{\"name\":\"n\",\"type\":\"NUMBER\",\"default\":2},{\"name\":\"mas\",\"type\":\"AUTHORITIES\",\"default\":[\"x\"]}")), MODULES, LIMITS);
        assertThat(definition.values(Map.of("set", json("\"s\""))).toString()).isEqualTo("{set=\"s\", n=2, mas=[\"x\"]}");
        for (var wrong : List.of("{}", "{\"set\":5}", "{\"set\":\"a\\u0000\"}", "{\"set\":\"a\",\"n\":\"2\"}", "{\"set\":\"a\",\"other\":1}", "{\"set\":\"a\",\"mas\":[]}", "{\"set\":\"a\",\"mas\":[1]}")) {
            var values = json(wrong).propertyStream().collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
            assertThatThrownBy(() -> definition.values(values)).as(wrong).isInstanceOf(VersionException.class);
        }
        // A text that looks like code stays a text.
        assertThat(Definition.value(json("\"${input.set}\""), Map.of()).asString()).isEqualTo("${input.set}");
        assertThat(Definition.value(json("{\"input\":\"set\"}"), Map.of("set", json("7"))).asInt()).isEqualTo(7);
    }
}
