package io.github.arnebdt.cimnemom.nmm.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.arnebdt.cimnemom.nmm.workflow.Progress.Row;
import io.github.arnebdt.cimnemom.nmm.workflow.Progress.Status;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Does random workflows in random sequences. After each change, no run can stand still. */
// [utest->dsn~workflow-runs~2]
class ProgressTest {

    /** Each text is "ID" or "ID after STEP:OUTCOME,OUTCOME STEP:OUTCOME". An ID with "?" is a check with the answers "yes" and "no", and "no" is a remark. */
    static Definition definition(String... steps) {
        return definition(1, steps);
    }

    static Definition definition(int attempts, String... steps) {
        var text = new ArrayList<String>();
        for (var step : steps) {
            var parts = step.split(" after | ");
            var after = new ArrayList<String>();
            for (int i = 1; i < parts.length; i++) {
                var condition = parts[i].split(":");
                after.add("{\"step\":\"" + condition[0] + "\",\"on\":[\"" + condition[1].replace(",", "\",\"") + "\"]}");
            }
            if (parts[0].endsWith("?")) {
                text.add("{\"id\":\"%s\",\"title\":\"%s\",\"task\":\"m/CHECK\",\"attempts\":%d,\"pause\":\"PT0S\",\"after\":[%s],\"answers\":[{\"name\":\"yes\",\"title\":\"Yes\"},{\"name\":\"no\",\"title\":\"No\",\"remark\":true}]}"
                        .formatted(parts[0].replace("?", ""), parts[0], attempts, String.join(",", after)));
                continue;
            }
            text.add("{\"id\":\"%s\",\"title\":\"%s\",\"task\":\"m/POWER_FLOW\",\"attempts\":%d,\"pause\":\"PT0S\",\"after\":[%s],\"status\":{\"done\":\"%s done\"}}"
                    .formatted(parts[0], parts[0], attempts, String.join(",", after), parts[0]));
        }
        return Definition.of("{\"format\":1,\"name\":\"w\",\"title\":\"W\",\"appliesTo\":\"STUDY\",\"triggers\":[{\"type\":\"MANUAL\"}],\"steps\":[" + String.join(",", text)
                + "],\"end\":{\"done\":\"complete\",\"failed\":\"not complete\",\"remarks\":\"complete, with remarks\"}}");
    }

    static JsonNode answer(String name) {
        return JsonMapper.shared().createObjectNode().put("answer", name);
    }

    static Definition random(Random random) {
        var steps = new ArrayList<String>();
        var checks = new HashSet<Integer>();
        int count = 1 + random.nextInt(9);
        for (int i = 0; i < count; i++) {
            var after = new StringBuilder();
            for (int j = 0; j < i; j++) {
                if (random.nextInt(3) == 0) {
                    after.append(after.isEmpty() ? " after " : " ").append("s").append(j).append(":").append((checks.contains(j) ? List.of("done", "yes", "no", "failed", "yes,failed", "yes,no") : List.of("done", "done", "failed", "done,failed"))
                            .get(random.nextInt(checks.contains(j) ? 6 : 4)));
                }
            }
            boolean isCheck = random.nextInt(4) == 0;
            if (isCheck) {
                checks.add(i);
            }
            steps.add("s" + i + (isCheck ? "?" : "") + after);
        }
        return definition(steps.toArray(String[]::new));
    }

    @Test
    @Tag("long")
    void eachRunEnds() {
        int count = Integer.getInteger("workflows", 20_000);
        for (int seed = 0; seed < count; seed++) {
            var random = new Random(seed);
            var definition = random(random);
            var rows = Progress.start(definition);
            var progress = new Progress(definition, rows);
            progress.advance();
            for (int starts = 0; starts < 4; starts++) {
                for (int changes = 0; progress.end == null; changes++) {
                    assertThat(changes).as("seed %d", seed).isLessThan(100);
                    var open = rows.stream().filter(row -> row.status == Status.READY).toList();
                    assertThat(open).as("The run stands still, seed %d", seed).isNotEmpty();
                    var row = open.get(random.nextInt(open.size()));
                    row.attempt++;
                    progress = new Progress(definition, rows);
                    switch (random.nextInt(10)) {
                        case 0 -> progress.end(Status.STOPPED, "x", true);
                        case 1, 2, 3 -> progress.failed(row, null, "x", true);
                        default -> {
                            boolean isCheck = definition.steps().get(row.position).isCheck();
                            progress.done(row, isCheck ? answer(random.nextBoolean() ? "yes" : "no") : null, !isCheck && random.nextBoolean() ? UUID.randomUUID() : null);
                        }
                    }
                    progress.advance();
                }
                assertThat(rows).as("seed %d", seed).allMatch(row -> row.status.isEnd());
                if (progress.end == Status.DONE) {
                    assertEachStepIsCorrect(definition, rows, progress, "seed " + seed);
                }
                boolean isFailed = progress.end != Status.DONE;
                var from = !isFailed || random.nextBoolean() ? definition.steps().get(random.nextInt(definition.steps().size())).id() : null;
                var rounds = rows.stream().map(row -> row.round).toList();
                var done = rows.stream().filter(row -> row.status == Status.DONE).map(row -> row.position).toList();
                progress = new Progress(definition, rows);
                progress.restart(from);
                progress.advance();
                // A run that failed always has work after "Continue".
                if (isFailed && from == null) {
                    assertThat(rows).as("continue, seed %d", seed).anyMatch(row -> row.status == Status.READY);
                    assertThat(done).as("seed %d", seed).allMatch(position -> rows.get(position).status == Status.DONE);
                    assertThat(rows).as("seed %d", seed).allMatch(row -> row.round == rounds.get(row.position));
                }
            }
        }
    }

    /** The rules of the design, without the code of the engine. */
    // [utest->dsn~workflow-checks~1]
    // [utest->dsn~workflow-remarks~1]
    private static void assertEachStepIsCorrect(Definition definition, List<Row> rows, Progress progress, String message) {
        var remarks = new ArrayList<String>();
        for (var step : definition.json().get("steps")) {
            var row = rows.get(definition.position(step.get("id").asString()));
            boolean isPermitted = true;
            for (var condition : step.path("after")) {
                var before = rows.get(definition.position(condition.get("step").asString()));
                var reached = switch (before.status) {
                    case DONE -> before.result == null ? List.of("done") : List.of("done", before.result.get("answer").asString());
                    case FAILED -> List.of("failed");
                    default -> List.<String>of();
                };
                isPermitted &= condition.get("on").valueStream().anyMatch(name -> reached.contains(name.asString()));
            }
            assertThat(row.status == Status.SKIPPED).as("%s, step %s", message, step).isEqualTo(!isPermitted);
            if (row.status == Status.FAILED) {
                remarks.add(step.get("title").asString() + (step.get("title").asString().endsWith("?") ? " failed." : ": failed.") + (row.isOpen ? " " + row.error : ""));
            } else if (row.status == Status.DONE && row.result != null && row.result.get("answer").asString().equals("no")) {
                remarks.add(step.get("title").asString() + " No.");
            }
        }
        assertThat(progress.reason).as(message).isEqualTo(remarks.isEmpty() ? null : String.join(" ", remarks));
        assertThat(progress.isReasonOpen).as(message).isTrue();
        assertThat(progress.events.getLast().statusName()).as(message).isEqualTo(remarks.isEmpty() ? "complete" : "complete, with remarks");
    }

    /** @param ends "+ID" for a success, "-ID" for a failure with a text for all, "!ID" for one with a text of a module, and "+ID=ANSWER" for a check */
    private static Progress run(Definition definition, List<Row> rows, String... ends) {
        var progress = new Progress(definition, rows);
        progress.advance();
        for (var end : ends) {
            var parts = end.substring(1).split("=");
            var row = rows.get(definition.position(parts[0]));
            assertThat(row.status).as(end).isEqualTo(Status.READY);
            row.attempt++;
            if (end.startsWith("+")) {
                progress.done(row, parts.length == 1 ? null : answer(parts[1]), null);
            } else {
                progress.failed(row, null, "bad", end.startsWith("-"));
            }
            progress.advance();
        }
        return progress;
    }

    private static String states(List<Row> rows) {
        return String.join(" ", rows.stream().map(row -> row.status.name()).toList());
    }

    /** Error 3 of the prototype. */
    // [utest->dsn~workflow-cancel~2]
    @Test
    void continueStartsTheFailedStep() {
        var definition = definition("a", "b after a:done", "c after b:done");
        var rows = Progress.start(definition);
        var progress = run(definition, rows, "+a", "-b");
        assertThat(progress.end).isEqualTo(Status.FAILED);
        assertThat(progress.reason).isEqualTo("b: bad");
        assertThat(progress.events.getLast().statusName()).isEqualTo("not complete");
        assertThat(states(rows)).isEqualTo("DONE FAILED SKIPPED".replace("SKIPPED", "STOPPED"));
        progress = new Progress(definition, rows);
        progress.restart(null);
        progress.advance();
        assertThat(states(rows)).isEqualTo("DONE READY WAITING");
        assertThat(rows.get(1).round).isZero();
    }

    @Test
    void aFailureThatAStepHandledStays() {
        var definition = definition("a", "b after a:done", "repair after b:failed", "c after repair:done");
        var rows = Progress.start(definition);
        assertThat(run(definition, rows, "+a", "-b", "+repair", "-c").end).isEqualTo(Status.FAILED);
        var progress = new Progress(definition, rows);
        progress.restart(null);
        progress.advance();
        assertThat(states(rows)).isEqualTo("DONE FAILED DONE READY");

        // The run stopped before the step for the failure did work. Then the failed step starts again.
        rows = Progress.start(definition);
        progress = run(definition, rows, "+a", "-b");
        assertThat(progress.end).isNull();
        progress.end(Status.STOPPED, "x", true);
        progress = new Progress(definition, rows);
        progress.restart(null);
        progress.advance();
        assertThat(states(rows)).isEqualTo("DONE READY WAITING WAITING");
    }

    @Test
    void aFailureWithoutAHandlerFailsTheRun() {
        var definition = definition("a", "b", "c after a:failed b:failed");
        assertThat(run(definition, Progress.start(definition), "-a", "+b").end).isEqualTo(Status.FAILED);
        assertThat(run(definition, Progress.start(definition), "-a", "-b", "+c").end).isEqualTo(Status.DONE);
        assertThat(run(definition, Progress.start(definition), "+a", "+b").end).isEqualTo(Status.DONE);
    }

    // [utest->dsn~workflow-checks~1]
    @Test
    void anAnswerSelectsTheNextSteps() {
        var definition = definition("a?", "b after a:yes", "c after a:no", "d after a:done", "e after a:no,failed", "f after b:done");
        var rows = Progress.start(definition);
        assertThat(run(definition, rows, "+a=yes", "+b", "+d", "+f").end).isEqualTo(Status.DONE);
        assertThat(states(rows)).isEqualTo("DONE DONE SKIPPED DONE SKIPPED DONE");
        rows = Progress.start(definition);
        var progress = run(definition, rows, "+a=no", "+c", "+d", "+e");
        assertThat(states(rows)).isEqualTo("DONE SKIPPED DONE DONE DONE SKIPPED");
        assertThat(progress.reason).isEqualTo("a? No.");
        assertThat(run(definition, Progress.start(definition), "!a", "+e").reason).isEqualTo("a? failed.");
        // A new answer after "Do again" selects different steps.
        progress = new Progress(definition, rows);
        progress.restart("a");
        assertThat(run(definition, rows, "+a=yes", "+b", "+d", "+f").reason).isNull();
        assertThat(states(rows)).isEqualTo("DONE DONE SKIPPED DONE SKIPPED DONE");
    }

    // [utest->dsn~workflow-remarks~1]
    @Test
    void aHandledFailureIsARemark() {
        var definition = definition("a", "b after a:done,failed");
        var progress = run(definition, Progress.start(definition), "!a", "+b");
        assertThat(progress.end).isEqualTo(Status.DONE);
        assertThat(progress.reason).isEqualTo("a: failed.");
        // A text of the engine, for example about the time limit, tells that the name of the failure is not the complete information.
        assertThat(run(definition, Progress.start(definition), "-a", "+b").reason).isEqualTo("a: failed. bad");
        assertThat(progress.events.getLast().statusName()).isEqualTo("complete, with remarks");
        progress = run(definition, Progress.start(definition), "+a", "+b");
        assertThat(progress.reason).isNull();
        assertThat(progress.events.getLast().statusName()).isEqualTo("complete");
        // The names come from the definition. An old definition has no name for this end.
        var old = Definition.of(definition.json().toString().replace(",\"remarks\":\"complete, with remarks\"", "").replace("\"done\":\"a done\"", "\"failed\":\"Data with errors.\""));
        progress = run(old, Progress.start(old), "!a", "+b");
        assertThat(progress.reason).isEqualTo("a: Data with errors.");
        assertThat(progress.events.getLast().statusName()).isEqualTo("complete");
        // A failure is not a remark, and its text stays.
        progress = run(definition, Progress.start(definition), "-a", "-b");
        assertThat(progress.reason).isEqualTo("b: bad");
        assertThat(progress.events.getLast().statusName()).isEqualTo("not complete");
    }

    @Test
    void againFromAStepGivesNewRounds() {
        var definition = definition("a", "b after a:done", "c after b:done", "d after a:done");
        var rows = Progress.start(definition);
        assertThat(run(definition, rows, "+a", "+b", "+c", "+d").end).isEqualTo(Status.DONE);
        var progress = new Progress(definition, rows);
        progress.restart("b");
        progress.advance();
        assertThat(states(rows)).isEqualTo("DONE READY WAITING DONE");
        assertThat(rows.stream().map(row -> row.round)).containsExactly(0, 1, 1, 0);
    }

    /** Each step with an attempt and without success can have an old attempt that continues. */
    @Test
    void anEndedStepNeedsAClose() {
        var definition = definition("a", "b", "c after b:done");
        var rows = Progress.start(definition);
        var progress = new Progress(definition, rows);
        progress.advance();
        rows.get(0).attempt = 1;
        progress.again(rows.get(0), "x", true, 0);
        progress.end(Status.STOPPED, "x", true);
        assertThat(rows.stream().map(row -> row.isClosing)).containsExactly(true, false, false);
        assertThat(rows.get(0).attempt).isEqualTo(2);
    }
}
