package io.github.arnebdt.cimnemom.nmm.workflow;

import io.github.arnebdt.cimnemom.nmm.access.DatasetType;
import io.github.arnebdt.cimnemom.nmm.config.EngineLimits;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.time.DateTimeException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * One workflow. It contains only data: no script, no expression, no class name and no address.
 *
 * @param end  the names for persons, for each end of a run
 * @param json the object that a person saved, with the present words
 */
// [impl->dsn~workflow-definitions~4]
public record Definition(String name, String title, DatasetType appliesTo, Set<Trigger> triggers, List<Input> inputs, Duration timeLimit, List<Step> steps,
                         Map<Outcome, String> end, JsonNode json) {

    /** The time limit of a run without its own one */
    static final Duration USUAL_TIME = Duration.ofHours(24);
    private static final Duration USUAL_STEP_TIME = Duration.ofHours(1);
    private static final Duration USUAL_PAUSE = Duration.ofSeconds(10);
    static final String COPY = "service/COPY";
    static final String VALIDATE = "service/VALIDATE";
    /** The names of modules that belong to the engine. */
    static final Set<String> RESERVED = Set.of("service", "person");
    private static final String CHECK = "CHECK";
    private static final String MODULE = "MODULE/";
    private static final Pattern NAME = Pattern.compile("[a-z][a-z0-9-]{0,39}");
    private static final Pattern ANSWER = Pattern.compile("[a-z][a-z0-9.-]{0,39}");
    private static final Pattern INPUT = Pattern.compile("[A-Za-z][A-Za-z0-9_-]{0,39}");

    /**
     * What a step can do. The examination and the form of a client use the same facts.
     *
     * @param name    the name of the task. The word MODULE replaces the name of each module that has this function.
     * @param types   the types of datasets in which the task can operate
     * @param members the members of a step that not all tasks use
     */
    // [impl->dsn~workflow-examination~1]
    public record TaskType(String name, List<DatasetType> types, List<String> members) {

        private static final List<TaskType> ALL = List.of(
                new TaskType(COPY, List.of(DatasetType.STUDY), List.of("status")),
                new TaskType(VALIDATE, List.of(DatasetType.MASTER_DATA, DatasetType.STUDY), List.of("authorities", "parameters", "status")),
                calculation("POWER_FLOW"), calculation("OUTAGES"), calculation("CAPACITY"),
                new TaskType(MODULE + CHECK, List.of(DatasetType.STUDY), List.of("authorities", "parameters", "answers")));

        private static TaskType calculation(String function) {
            return new TaskType(MODULE + function, List.of(DatasetType.STUDY), List.of("authorities", "resultAuthority", "require", "parameters", "status"));
        }

        /** The type of a task with the name of a module, or null. */
        private static TaskType of(String task) {
            var name = task.startsWith("service/") ? task : MODULE + task.substring(task.indexOf('/') + 1);
            return ALL.stream().filter(type -> type.name().equals(name)).findFirst().orElse(null);
        }
    }

    /**
     * What a definition can contain, for the form of a client.
     *
     * @param attempts     the usual number of attempts of a step
     * @param pause        the usual pause between two attempts
     * @param timeLimit    the usual time limit of a step
     * @param runTimeLimit the usual time limit of a run
     * @param answers      the answers of each check in the supplied workflows. The key is the task. The description of a module does not contain its answers.
     */
    public record Options(List<TaskType> tasks, int attempts, Duration pause, Duration timeLimit, Duration runTimeLimit, Map<String, JsonNode> answers) {
    }

    /** @param supplied the supplied workflows. Nobody examined them. */
    // [impl->dsn~workflow-examination~1]
    static Options options(EngineLimits limits, List<JsonNode> supplied) {
        var reader = new Reader(null, limits);
        var answers = new TreeMap<String, JsonNode>();
        for (var definition : supplied) {
            definition.path("steps").valueStream().filter(step -> step.path("task").isString() && step.path("answers").isArray())
                    .forEach(step -> answers.putIfAbsent(step.get("task").asString(), step.get("answers")));
        }
        return new Options(TaskType.ALL, 1, reader.usual(USUAL_PAUSE), reader.usual(USUAL_STEP_TIME), reader.usual(USUAL_TIME), answers);
    }

    enum Trigger { MANUAL, NEW_STUDY }

    enum InputType { TEXT, NUMBER, BOOLEAN, AUTHORITIES }

    /** The end of a step or of a run. Only a run has REMARKS: it is a success, but the user must read something. */
    enum Outcome {
        DONE, FAILED, REMARKS;

        String text() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** A value that the user gives at the start. */
    record Input(String name, String title, InputType type, JsonNode value) {
    }

    /**
     * One possible answer of a check.
     *
     * @param title    the text for persons
     * @param isRemark true if the run must tell this answer at its end
     */
    // [impl->dsn~workflow-checks~1]
    record Answer(String name, String title, boolean isRemark) {
    }

    /** The start of a text about a step. */
    static String label(String title) {
        return title + (title.endsWith("?") ? " " : ": ");
    }

    /** For example "Version of CGMES: CGMES 3.0." The title of a check can be a question. */
    static String sentence(String title, String name) {
        return label(title) + name + (name.endsWith(".") ? "" : ".");
    }

    /** @param on the ends of the step that permit the next one: "done", "failed", or the name of an answer */
    record After(String step, Set<String> on) {

        boolean permitsFailure() {
            return on.contains(Outcome.FAILED.text());
        }

        /** @param answer the answer of a check that is complete, or null */
        boolean permits(Outcome outcome, String answer) {
            return on.contains(outcome.text()) || outcome == Outcome.DONE && answer != null && on.contains(answer);
        }
    }

    /**
     * @param all      if true, a module must have a result for each scenario time
     * @param attempts the number of attempts after technical failures
     * @param status   the names for persons and for the history
     * @param answers  the possible answers of a check. The list is empty for all other tasks.
     */
    record Step(String id, String title, String task, List<After> after, Map<String, JsonNode> parameters, JsonNode authorities, JsonNode resultAuthority, boolean all,
                int attempts, Duration pause, Duration timeLimit, Map<Outcome, String> status, List<Answer> answers) {

        /** The module, or "service". */
        String module() {
            return task.substring(0, task.indexOf('/'));
        }

        boolean isModule() {
            return !module().equals("service");
        }

        String function() {
            return task.substring(task.indexOf('/') + 1);
        }

        boolean isCheck() {
            return isModule() && function().equals(CHECK);
        }

        /** The answer in the result of a check, or null. */
        Answer answer(JsonNode result) {
            var name = result == null ? null : result.path(Report.ANSWER).asString(null);
            return answers.stream().filter(answer -> answer.name().equals(name)).findFirst().orElse(null);
        }

        /** The name for persons at the end of the step, or null. */
        String nameOf(Outcome outcome, JsonNode result) {
            var answer = outcome == Outcome.DONE ? answer(result) : null;
            return answer == null ? status.get(outcome) : answer.title();
        }
    }

    /**
     * @param step   the identifier of the step, or null
     * @param member the place of the value in the step, or in the definition if there is no step. For example "timeLimit" or "answers/0/name". Null for a
     *               problem that does not concern one value.
     */
    public record Problem(String step, String member, String text) {

        Problem(String step, String text) {
            this(step, null, text);
        }
    }

    /** The definition is not correct. */
    public static final class ProblemsException extends VersionException {
        private final transient List<Problem> problems;

        ProblemsException(List<Problem> problems) {
            super(Code.INVALID, problems.stream().limit(5).map(problem -> (problem.step() == null ? "" : "Step " + problem.step() + ": ") + problem.text())
                    .collect(Collectors.joining(" ")));
            this.problems = problems;
        }

        public List<Problem> problems() {
            return problems;
        }
    }

    int position(String id) {
        for (int i = 0; i < steps.size(); i++) {
            if (steps.get(i).id().equals(id)) {
                return i;
            }
        }
        throw new VersionException(Code.INVALID, "The workflow has no step " + id + ".");
    }

    /** Test if other work follows a failure of this step. */
    boolean hasWorkAfterFailure(int position) {
        var id = steps.get(position).id();
        return steps.stream().flatMap(step -> step.after().stream()).anyMatch(after -> after.step().equals(id) && after.permitsFailure());
    }

    /** Test if the task changes the data of its branch. The copy makes its own dataset. */
    // [impl->dsn~workflow-rights~3]
    static boolean savesData(String task) {
        return task.endsWith("/POWER_FLOW");
    }

    /** Read a definition that the service examined before. The limits for a new definition do not apply. */
    static Definition of(JsonNode json) {
        return new Reader(null, null).read(withPresentNames(json));
    }

    static Definition of(String text) {
        return of(JsonMapper.shared().readTree(text));
    }

    /**
     * Read a new definition.
     *
     * @param modules the names of the modules in the configuration
     * @param limits  the limits for a new definition
     * @throws ProblemsException with all problems
     */
    static Definition of(JsonNode json, Set<String> modules, EngineLimits limits) {
        return new Reader(modules, limits).read(withPresentNames(json));
    }

    /**
     * The definition with the present words. A study had the name "scenario" before 29 December 2026. A stored text keeps the old words, because the
     * approval of an administrator applies only to exactly this text.
     */
    // [impl->dsn~study-names~1]
    static JsonNode withPresentNames(JsonNode json) {
        if (!(json instanceof ObjectNode)) {
            return json;
        }
        var result = (ObjectNode) json.deepCopy();
        replace(result, "appliesTo", "SCENARIO", DatasetType.STUDY.name());
        result.path("triggers").valueStream().forEach(trigger -> replace(trigger, "type", "NEW_SCENARIO", Trigger.NEW_STUDY.name()));
        return result;
    }

    private static void replace(JsonNode node, String member, String old, String present) {
        if (node instanceof ObjectNode object && object.path(member).isString() && object.get(member).asString().equals(old)) {
            object.put(member, present);
        }
    }

    static boolean isName(String name) {
        return name != null && NAME.matcher(name).matches();
    }

    /** The values of a run: the inputs of the user, and the constants of the definition for all others. */
    Map<String, JsonNode> values(Map<String, JsonNode> given) {
        var result = new LinkedHashMap<String, JsonNode>();
        var all = given == null ? Map.<String, JsonNode>of() : given;
        for (var name : all.keySet()) {
            if (inputs.stream().noneMatch(input -> input.name().equals(name))) {
                throw new VersionException(Code.INVALID, "The workflow " + this.name + " has no input " + name + ".");
            }
        }
        for (var input : inputs) {
            var value = all.get(input.name());
            if (value == null || value.isNull()) {
                value = input.value();
            }
            if (value == null) {
                throw new VersionException(Code.INVALID, "The input " + input.name() + " is missing.");
            }
            if (!isType(value, input.type())) {
                throw new VersionException(Code.INVALID, "The input " + input.name() + " must have the type " + input.type() + ".");
            }
            result.put(input.name(), value);
        }
        return result;
    }

    /** Replace a parameter that consists of {"input": "NAME"}. All other values stay. */
    static JsonNode value(JsonNode parameter, Map<String, JsonNode> inputs) {
        var name = reference(parameter);
        return name == null ? parameter : inputs.get(name);
    }

    /** The authorities of a step. A step without them gives an empty list. */
    static List<String> texts(JsonNode parameter, Map<String, JsonNode> inputs) {
        var value = parameter == null ? null : value(parameter, inputs);
        return value == null || value.isNull() ? List.of() : value.isArray() ? value.valueStream().map(JsonNode::asString).toList() : List.of(value.asString());
    }

    /** The user enters this value at the start. */
    static boolean isInput(JsonNode parameter) {
        return reference(parameter) != null;
    }

    private static String reference(JsonNode value) {
        return value instanceof ObjectNode object && object.size() == 1 && object.path("input").isString() ? object.get("input").asString() : null;
    }

    private static boolean isType(JsonNode value, InputType type) {
        return isStorable(value) && switch (type) {
            case TEXT -> value.isString();
            case NUMBER -> value.isNumber();
            case BOOLEAN -> value.isBoolean();
            case AUTHORITIES -> value.isArray() && !value.isEmpty() && value.valueStream().allMatch(item -> item.isString() && !item.asString().isBlank());
        };
    }

    /** PostgreSQL has no zero character, and JSON has no infinite number. */
    private static boolean isStorable(JsonNode value) {
        if (value.isContainer()) {
            return value.propertyStream().allMatch(entry -> entry.getKey().indexOf('\0') < 0) && value.valueStream().allMatch(Definition::isStorable);
        }
        return value.isString() ? value.asString().indexOf('\0') < 0 : !value.isFloatingPointNumber() || Double.isFinite(value.asDouble());
    }

    /** Reads the JSON and collects all problems. After a problem, each value has a correct type, thus the examination continues. */
    private static final class Reader {

        /** The conditions that each step permits. */
        private static final Set<String> ENDS = Set.of(Outcome.DONE.text(), Outcome.FAILED.text());

        /** Null if the service examined the definition before. */
        private final Set<String> modules;
        /** Null at the same time. An operator can decrease a limit, but the runs of older definitions must continue. */
        private final EngineLimits limits;
        private final List<Problem> problems = new ArrayList<>();
        /** The place of each condition in its list. An incorrect entry before it is not in the list of the step. */
        private final Map<After, String> places = new IdentityHashMap<>();
        private String step;
        /** The start of the member in each problem, for example "answers/0/" */
        private String place = "";

        private Reader(Set<String> modules, EngineLimits limits) {
            this.modules = modules;
            this.limits = limits;
        }

        /** The text for the administrator is only in the answer about a new definition. */
        private static String advice(String setting) {
            return " An administrator can increase the setting nmm.engine." + setting + ".";
        }

        private Duration longest() {
            return limits == null ? EngineLimits.LONGEST : limits.longestTime();
        }

        private Duration usual(Duration time) {
            return time.compareTo(longest()) < 0 ? time : longest();
        }

        /**
         * Ends the examination after too many problems.
         *
         * @param member the value in the present object, or null for the object itself
         */
        private void problem(String member, String text) {
            var whole = member == null ? place.replaceAll("/$", "") : place + member;
            problems.add(new Problem(step, whole.isEmpty() ? null : whole, text));
            // A small incorrect definition must not make a large answer.
            if (limits != null && problems.size() == limits.maxProblems()) {
                problems.add(new Problem(null, "There are more problems. Correct these first."));
                throw new ProblemsException(problems);
            }
        }

        private Definition read(JsonNode json) {
            if (!(json instanceof ObjectNode root)) {
                throw new ProblemsException(List.of(new Problem(null, "The definition must be a JSON object.")));
            }
            if (modules != null && !isStorable(root)) {
                throw new ProblemsException(List.of(new Problem(null, "The definition contains a character or a number that the database cannot store.")));
            }
            if (limits != null && root.toString().length() > limits.maxSize().toBytes()) {
                throw new ProblemsException(List.of(new Problem(null, "The definition is larger than " + limits.maxSize().toBytes() + " bytes." + advice("max-size"))));
            }
            members(root, "format", "name", "title", "appliesTo", "triggers", "inputs", "timeLimit", "steps", "end");
            if (!root.path("format").isIntegralNumber() || !root.path("format").asString().equals("1")) {
                problem("format", "The member format must be 1.");
            }
            var name = text(root, "name", true);
            if (!isName(name)) {
                problem("name", "The name must start with a small letter. It has a maximum of 40 small letters, digits and hyphens.");
            }
            var type = value(DatasetType.class, root, "appliesTo", "appliesTo");
            var triggers = new HashSet<Trigger>();
            for (var item : each("triggers", list(root, "triggers"))) {
                if (object(item, "Each trigger", "type") instanceof ObjectNode trigger) {
                    var found = value(Trigger.class, trigger, "type", "type of a trigger");
                    if (found != null && !triggers.add(found)) {
                        problem("type", "The trigger " + found + " occurs two times.");
                    }
                }
            }
            place = "";
            if (triggers.isEmpty()) {
                problem("triggers", "A workflow needs a trigger.");
            }
            var inputs = inputs(root);
            // The type is null if it is not correct. The other examinations continue.
            var types = new HashMap<String, InputType>();
            inputs.forEach(input -> types.putIfAbsent(input.name(), input.type()));
            var steps = steps(root, type, types);
            step = null;
            if (steps.stream().anyMatch(item -> item.task().equals(COPY)) != triggers.contains(Trigger.NEW_STUDY)) {
                problem("triggers", "The step " + COPY + " and the trigger NEW_STUDY belong together. Use both or none.");
            }
            if (type == DatasetType.MASTER_DATA && triggers.contains(Trigger.NEW_STUDY)) {
                problem("triggers", "A workflow for master data has only the trigger MANUAL.");
            }
            var result = new Definition(name, text(root, "title", true), type, triggers, inputs, duration(root, "timeLimit", USUAL_TIME, 1), steps, names(root, "end", Outcome.values()), root);
            if (!problems.isEmpty()) {
                throw new ProblemsException(problems);
            }
            return result;
        }

        private List<Input> inputs(ObjectNode root) {
            var result = new ArrayList<Input>();
            var items = list(root, "inputs");
            if (limits != null && items.size() > limits.maxInputs()) {
                problem("inputs", "A workflow has a maximum of " + limits.maxInputs() + " inputs." + advice("max-inputs"));
                return result;
            }
            for (var item : each("inputs", items)) {
                if (!(object(item, "Each input", "name", "title", "type", "default") instanceof ObjectNode input)) {
                    continue;
                }
                var name = text(input, "name", true);
                if (!INPUT.matcher(name).matches() || result.stream().anyMatch(other -> other.name().equals(name))) {
                    problem("name", "The name of the input \"" + name + "\" is not correct, or it occurs two times.");
                }
                var type = value(InputType.class, input, "type", "type of the input " + name);
                var value = input.get("default");
                if (value != null && type != null && !isType(value, type)) {
                    problem("default", "The default of the input " + name + " does not have the type " + type + ".");
                }
                result.add(new Input(name, input.has("title") ? text(input, "title", false) : name, type, value));
            }
            place = "";
            return result;
        }

        private List<Step> steps(ObjectNode root, DatasetType type, Map<String, InputType> inputs) {
            var result = new ArrayList<Step>();
            var items = list(root, "steps");
            if (items.isEmpty()) {
                problem("steps", "A workflow needs a step.");
                return result;
            }
            if (limits != null && items.size() > limits.maxSteps()) {
                problem("steps", "A workflow has a maximum of " + limits.maxSteps() + " steps." + advice("max-steps"));
                return result;
            }
            var ids = new HashMap<String, Integer>();
            for (int i = 0; i < items.size(); i++) {
                step = items.get(i).path("id").isString() && !items.get(i).get("id").asString().isEmpty() ? items.get(i).get("id").asString() : "number " + (i + 1);
                if (object(items.get(i), "Each step", "id", "title", "task", "after", "parameters", "authorities", "resultAuthority", "require", "attempts", "pause", "timeLimit",
                        "status", "answers") instanceof ObjectNode item) {
                    var id = item.path("id").isString() ? item.get("id").asString() : "";
                    if (!isName(id)) {
                        problem("id", "The identifier must start with a small letter. It has a maximum of 40 small letters, digits and hyphens.");
                    } else if (ids.put(id, i) != null) {
                        problem("id", "The identifier occurs two times.");
                    }
                    result.add(step(item, id, type, inputs));
                }
            }
            for (var item : result) {
                step = item.id();
                var before = new HashSet<String>();
                for (var after : item.after()) {
                    place = places.get(after);
                    if (!ids.containsKey(after.step()) || !before.add(after.step())) {
                        problem("step", "The step before it, \"" + after.step() + "\", does not exist or occurs two times.");
                    } else if (after.permitsFailure() && result.stream().anyMatch(other -> other.id().equals(after.step()) && other.task().equals(COPY))) {
                        problem("on", "No step can follow a failure of the copy, because there is no data.");
                    } else {
                        result.stream().filter(other -> other.id().equals(after.step())).findFirst().ifPresent(other -> checkAnswers(after, other));
                    }
                }
                place = "";
                if (item.task().equals(COPY) ? item != result.getFirst() || !item.after().isEmpty() : item.after().isEmpty() && result.getFirst().task().equals(COPY)) {
                    problem("after", "The step with the task " + COPY + " must be the first one, and all others must follow it.");
                }
            }
            if (problems.isEmpty()) {
                checkLoops(result);
            }
            return result;
        }

        // [impl->dsn~workflow-checks~1]
        private void checkAnswers(After after, Step before) {
            var known = before.answers().stream().map(Answer::name).toList();
            after.on().stream().filter(name -> !ENDS.contains(name) && !known.contains(name)).sorted().forEach(name ->
                    problem("on", "The step " + before.id() + " has no answer \"" + name + "\". The member on contains \"done\", \"failed\", or names of its answers."));
        }

        private Step step(ObjectNode item, String id, DatasetType type, Map<String, InputType> inputs) {
            var task = text(item, "task", true);
            checkTask(task, type);
            var after = new ArrayList<After>();
            var conditions = list(item, "after");
            if (limits != null && conditions.size() > limits.maxSteps()) {
                problem("after", "The member after has more entries than the workflow has steps.");
                conditions = List.of();
            }
            for (var entry : each("after", conditions)) {
                if (object(entry, "Each entry of after", "step", "on") instanceof ObjectNode condition) {
                    var on = new HashSet<String>();
                    for (var value : list(condition, "on")) {
                        if (value.isString()) {
                            on.add(value.asString());
                        } else {
                            problem("on", "The member on contains only \"done\", \"failed\", and names of answers.");
                        }
                    }
                    if (condition.has("on") && on.isEmpty()) {
                        problem("on", "The member on needs a value.");
                    }
                    var next = new After(text(condition, "step", true), on.isEmpty() ? Set.of(Outcome.DONE.text()) : on);
                    places.put(next, place);
                    after.add(next);
                }
            }
            place = "";
            var parameters = new LinkedHashMap<String, JsonNode>();
            if (item.get("parameters") instanceof ObjectNode values) {
                values.propertyStream().forEach(entry -> parameters.put(entry.getKey(), entry.getValue()));
            } else if (item.has("parameters")) {
                problem("parameters", "The member parameters must be an object.");
            }
            parameters.forEach((name, value) -> checkParameter(name, value, inputs));
            if (task.equals(COPY) && !parameters.isEmpty() || task.equals(VALIDATE) && !parameters.keySet().equals(Set.of("ruleSet"))) {
                problem("parameters", task.equals(COPY) ? "This task has no parameters." : "This task needs exactly the parameter ruleSet.");
            } else if (task.equals(VALIDATE) && !isType(parameters.get("ruleSet"), InputType.TEXT) && !isInput(parameters.get("ruleSet"), InputType.TEXT, inputs)) {
                problem("parameters/ruleSet", "The parameter ruleSet must be a text.");
            }
            boolean isModule = !task.startsWith("service/");
            var authorities = authority(item, "authorities", InputType.AUTHORITIES, inputs, uses(task, "authorities"));
            boolean isCheck = isModule && task.endsWith("/" + CHECK);
            var result = authority(item, "resultAuthority", InputType.TEXT, inputs, uses(task, "resultAuthority"));
            var require = item.get("require");
            if (require != null && (!uses(task, "require") || !require.isString() || !List.of("ALL", "ONE").contains(require.asString()))) {
                problem("require", "The member require is ALL or ONE. Only a calculation can have it.");
            }
            int attempts = 1;
            if (item.has("attempts")) {
                var value = item.get("attempts");
                if (value.isIntegralNumber() && value.canConvertToInt() && value.asInt() >= 1 && (limits == null || value.asInt() <= limits.maxAttempts())) {
                    attempts = value.asInt();
                } else {
                    problem("attempts", "The member attempts must be a number from 1" + (limits == null ? "." : " to " + limits.maxAttempts() + "." + advice("max-attempts")));
                }
            }
            var pause = duration(item, "pause", USUAL_PAUSE, 0);
            var limit = duration(item, "timeLimit", USUAL_STEP_TIME, 1);
            return new Step(id, text(item, "title", true), task, after, parameters, authorities, result, require == null || !require.asString("").equals("ONE"), attempts, pause, limit,
                    names(item, "status", Outcome.DONE, Outcome.FAILED), answers(item, isCheck));
        }

        // [impl->dsn~workflow-checks~1]
        private List<Answer> answers(ObjectNode item, boolean isCheck) {
            var result = new ArrayList<Answer>();
            if (!isCheck) {
                if (item.has("answers")) {
                    problem("answers", "Only a task with the function " + CHECK + " has the member answers.");
                }
                return result;
            }
            if (item.has("status")) {
                problem("status", "A check does not use the member status. The title of its answer is the name.");
            }
            for (var entry : each("answers", list(item, "answers"))) {
                var answer = object(entry, "Each answer", "name", "title", "remark");
                if (answer != null) {
                    var name = text(answer, "name", true);
                    if (!ANSWER.matcher(name).matches() || ENDS.contains(name) || result.stream().anyMatch(other -> other.name().equals(name))) {
                        problem("name", "The name of the answer \"" + name + "\" is not correct, or it occurs two times. It starts with a small letter, and it has a maximum of 40 small letters, digits, "
                                + "points and hyphens. The names \"done\" and \"failed\" have a different meaning.");
                    }
                    if (answer.has("remark") && !answer.get("remark").isBoolean()) {
                        problem("remark", "The member remark must be true or false.");
                    }
                    result.add(new Answer(name, text(answer, "title", true), answer.path("remark").asBoolean(false)));
                }
            }
            place = "";
            if (result.isEmpty()) {
                problem("answers", "A check needs the member answers with a minimum of one answer.");
            }
            return result;
        }

        /** Test if the task uses this member of a step. An unknown task makes no second problem. */
        private static boolean uses(String task, String member) {
            var type = TaskType.of(task);
            return type != null ? type.members().contains(member) : !task.startsWith("service/") || member.equals("authorities");
        }

        // [impl->dsn~workflow-types~3]
        private void checkTask(String task, DatasetType type) {
            if (task.equals(VALIDATE)) {
                return;
            }
            var parts = task.split("/", -1);
            var found = TaskType.of(task);
            boolean isModule = found != null && parts.length == 2 && !RESERVED.contains(parts[0]) && (modules == null || modules.contains(parts[0]));
            if (!isModule && !task.equals(COPY)) {
                problem("task", "The task \"" + task + "\" does not exist, or its module is not in the configuration.");
            } else if (type != null && !found.types().contains(type)) {
                problem("task", isModule && parts[1].equals(CHECK) ? "A check with a module is only for a study." : isModule ? "A calculation needs data with times, and master data has none. Make a study, and calculate there."
                        : "The task " + COPY + " is only for a study.");
            }
        }

        private void checkParameter(String name, JsonNode value, Map<String, InputType> inputs) {
            if (value.isNull()) {
                problem("parameters/" + name, "The parameter " + name + " has no value.");
            } else if (value.isContainer()) {
                var input = reference(value);
                if (input == null) {
                    problem("parameters/" + name, "The parameter " + name + " must be a constant or {\"input\": \"NAME\"}.");
                } else if (!inputs.containsKey(input)) {
                    problem("parameters/" + name, "The input " + input + " does not exist.");
                }
            }
        }

        /** Test if the value names an input of this type. An input whose own type is not correct makes no second problem. */
        private static boolean isInput(JsonNode value, InputType type, Map<String, InputType> inputs) {
            var name = reference(value);
            return name != null && inputs.containsKey(name) && (inputs.get(name) == null || inputs.get(name) == type);
        }

        private JsonNode authority(ObjectNode item, String name, InputType type, Map<String, InputType> inputs, boolean isPermitted) {
            var value = item.get(name);
            if (value == null) {
                return null;
            }
            if (!isPermitted) {
                problem(name, "The task does not use the member " + name + ".");
            } else if (!isType(value, type) && !isInput(value, type, inputs)) {
                problem(name, "The member " + name + " must have the type " + type + ", or name an input of this type.");
            }
            return value;
        }

        private void checkLoops(List<Step> steps) {
            var done = new HashSet<String>();
            for (int before = -1; before != done.size(); ) {
                before = done.size();
                steps.stream().filter(item -> item.after().stream().allMatch(after -> done.contains(after.step()))).forEach(item -> done.add(item.id()));
            }
            steps.stream().filter(item -> !done.contains(item.id())).forEach(item -> {
                step = item.id();
                problem("after", "The step is in a loop, or after a loop.");
            });
        }

        private void members(ObjectNode node, String... names) {
            var known = Set.of(names);
            node.propertyStream().map(Map.Entry::getKey).filter(name -> !known.contains(name)).forEach(name -> problem(name, "The member \"" + name + "\" is not known."));
        }

        private ObjectNode object(JsonNode node, String what, String... names) {
            if (node instanceof ObjectNode object) {
                members(object, names);
                return object;
            }
            problem(null, what + " must be an object.");
            return null;
        }

        private List<JsonNode> list(ObjectNode node, String name) {
            if (node.get(name) instanceof ArrayNode array) {
                return array.valueStream().toList();
            }
            if (node.has(name)) {
                problem(name, "The member " + name + " must be a list.");
            }
            return List.of();
        }

        /** The entries of a list. While the caller examines an entry, all problems name its place in the list. The caller sets {@link #place} back at the end. */
        private Iterable<JsonNode> each(String name, List<JsonNode> items) {
            return () -> IntStream.range(0, items.size()).mapToObj(i -> {
                place = name + "/" + i + "/";
                return items.get(i);
            }).iterator();
        }

        private String text(ObjectNode node, String name, boolean isNecessary) {
            var value = node.get(name);
            if (value == null ? isNecessary : !value.isString() || value.asString().isBlank() || value.asString().length() > 1000) {
                problem(name, "The member " + name + " must be a text with a maximum of 1000 characters.");
                return "";
            }
            return value == null ? "" : value.asString().strip();
        }

        private Map<Outcome, String> names(ObjectNode node, String name, Outcome... outcomes) {
            var result = new HashMap<Outcome, String>();
            place = name + "/";
            if (node.has(name) && object(node.get(name), "The member " + name, Stream.of(outcomes).map(Outcome::text).toArray(String[]::new)) instanceof ObjectNode names) {
                for (var outcome : outcomes) {
                    if (names.has(outcome.text())) {
                        result.put(outcome, text(names, outcome.text(), true));
                    }
                }
            }
            place = "";
            return result;
        }

        private <E extends Enum<E>> E value(Class<E> type, ObjectNode node, String member, String what) {
            var value = node.get(member);
            for (var constant : type.getEnumConstants()) {
                if (value != null && value.isString() && value.asString().equals(constant.name())) {
                    return constant;
                }
            }
            problem(member, "The " + what + " must be one of " + List.of(type.getEnumConstants()).stream().map(Enum::name).collect(Collectors.joining(", ")) + ".");
            return null;
        }

        private Duration duration(ObjectNode node, String name, Duration initial, long minimum) {
            if (!node.has(name)) {
                return usual(initial);
            }
            try {
                var value = node.get(name).isString() ? Duration.parse(node.get(name).asString()) : null;
                if (value != null && value.compareTo(Duration.ofSeconds(minimum)) >= 0 && value.compareTo(longest()) <= 0) {
                    return value;
                }
            } catch (DateTimeException | ArithmeticException e) {
                // The message below is sufficient.
            }
            problem(name, "The member " + name + " must be a duration such as PT30M, with a maximum of " + longest() + "." + (limits == null ? "" : advice("longest-time")));
            return usual(initial);
        }
    }
}
