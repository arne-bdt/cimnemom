package io.github.arnebdt.cimnemom.nmm.workflow;

import io.github.arnebdt.cimnemom.nmm.access.CalculationKeys;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.calculation.ModuleClient;
import io.github.arnebdt.cimnemom.nmm.calculation.ModuleClient.CheckRequest;
import io.github.arnebdt.cimnemom.nmm.calculation.ModuleClient.Reply;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.context.Contexts;
import io.github.arnebdt.cimnemom.nmm.workflow.Definition.Answer;
import io.github.arnebdt.cimnemom.nmm.workflow.Report.Kind;
import io.github.arnebdt.cimnemom.nmm.workflow.Work.Call;
import java.time.Duration;
import java.time.Instant;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Asks a module one question about the newest data. The module can only read, and its answer is one of those in the definition. */
// [impl->dsn~workflow-checks~1]
@Component
class CheckTask implements Task {

    /** The time between two attempts, if the module gives no answer. */
    private static final Duration PAUSE = Duration.ofSeconds(1);
    /** The service has too many requests of this user now. This changes without a person. */
    private static final int TOO_MANY = 429;

    private final ModuleClient modules;
    private final CalculationKeys keys;
    private final Contexts contexts;
    private final StepData data;
    private final Users users;
    private final Duration patience;

    CheckTask(ModuleClient modules, CalculationKeys keys, Contexts contexts, StepData data, Users users, NmmSettings settings) {
        this.modules = modules;
        this.keys = keys;
        this.contexts = contexts;
        this.data = data;
        this.users = users;
        this.patience = settings.calculations().workflowWait();
    }

    @Override
    public Report execute(Call call) throws Exception {
        var attempt = call.attempt();
        var step = attempt.step();
        var commit = data.newest(call);
        var authorities = Definition.texts(step.authorities(), attempt.inputs());
        var times = data.times(contexts, attempt, commit, authorities);
        // Without a branch, the key can only read.
        var key = keys.create(users.current(), attempt.dataset(), commit.toString(), null);
        try {
            var reply = ask(call, new CheckRequest(attempt.dataset(), commit.toString(), authorities, times, StepData.parameters(attempt), key));
            return report(step, reply, keys.hasError(key));
        } finally {
            keys.end(key);
        }
    }

    /** A module that starts again loses nothing. Thus wait for it, and ask again. The same applies if there are too many requests now. */
    private Reply ask(Call call, CheckRequest request) throws InterruptedException {
        var name = call.attempt().step().module();
        for (Instant first = null; ; Thread.sleep(PAUSE)) {
            var reply = modules.check(name, request);
            // The end of this attempt interrupts the request. Then the module has no problem.
            call.check();
            if (reply.kind() != Reply.Kind.SILENCE && !isBusy(reply)) {
                return reply;
            }
            var now = Instant.now();
            if (first == null) {
                first = now;
                call.progress(problem(name, reply) + " The server asks again.");
            } else if (now.isAfter(first.plus(patience))) {
                return reply;
            }
        }
    }

    private static boolean isBusy(Reply reply) {
        return reply.kind() == Reply.Kind.REJECTED && reply.status() == TOO_MANY;
    }

    /** Why the module gives no answer now. */
    private static String problem(String name, Reply reply) {
        return isBusy(reply) ? "The module " + name + " cannot answer, because there are too many requests." : "The module " + name + " does not answer.";
    }

    /** @param hasError true if this service or the store gave an error to the module */
    private static Report report(Definition.Step step, Reply reply, boolean hasError) {
        return switch (reply.kind()) {
            case ANSWER -> report(step, reply.answer());
            case REJECTED -> isBusy(reply) ? Report.known(Kind.TECHNICAL, problem(step.module(), reply)) : Report.failed(Kind.RESULT, reply.detail());
            case ERROR -> Report.failed(hasError ? Kind.INTERRUPTED : Kind.TECHNICAL, reply.detail());
            case TOO_LATE -> Report.known(Kind.TECHNICAL, "The module " + step.module() + " gave no answer before the end of its time. An administrator can increase the setting nmm.calculations.check-timeout.");
            case TOO_LARGE -> Report.known(Kind.RESULT, "The answer of the module " + step.module() + " is too large. An administrator can increase the setting nmm.calculations.max-check-answer.");
            case SILENCE -> Report.known(Kind.TECHNICAL, problem(step.module(), reply));
        };
    }

    private static Report report(Definition.Step step, ModuleClient.Answer answer) {
        var result = result(answer);
        if (step.answer(result) == null) {
            return Report.failed(Kind.RESULT, "The module " + step.module() + " gave the answer \"" + answer.answer() + "\". The definition of the workflow permits only "
                    + step.answers().stream().map(Answer::name).collect(Collectors.joining(", ")) + ".");
        }
        return Report.done(result, null);
    }

    private static JsonNode result(ModuleClient.Answer answer) {
        var json = JsonMapper.shared().createObjectNode().put(Report.ANSWER, answer.answer());
        if (answer.text() != null) {
            json.put("text", answer.text());
        }
        if (answer.values() != null && !answer.values().isEmpty()) {
            json.set("values", JsonMapper.shared().valueToTree(answer.values()));
        }
        return json;
    }
}
