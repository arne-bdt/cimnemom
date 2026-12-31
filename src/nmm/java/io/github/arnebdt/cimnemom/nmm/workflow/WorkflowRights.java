package io.github.arnebdt.cimnemom.nmm.workflow;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.arnebdt.cimnemom.nmm.access.Grants;
import io.github.arnebdt.cimnemom.nmm.access.Grants.Grant;
import io.github.arnebdt.cimnemom.nmm.access.Right;
import io.github.arnebdt.cimnemom.nmm.access.User;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.workflow.Definition.Step;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.web.Access.Operation;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * Tells what a workflow can do. A workflow has its own permissions, and it never gets those of a person. Its permissions have an effect only
 * after an administrator approved its present definition.
 */
// [impl->dsn~workflow-rights~3]
// [impl->dsn~workflow-approval~2]
@Component
class WorkflowRights {

    private static final Set<Operation> READ = EnumSet.of(Operation.READ);
    private static final Set<Operation> CHANGE = EnumSet.allOf(Operation.class);
    private static final String ASK = " An administrator can add this on the page Permissions.";

    /**
     * A permission that a step needs.
     *
     * @param step        the identifier of the step, or null for the complete workflow
     * @param isNecessary false if the step needs it only for some data. Then the workflow can start.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Missing(String step, String text, boolean isNecessary) {
    }

    /**
     * What the page of a workflow shows.
     *
     * @param definition  the hash of the present definition. A client sends it with the approval.
     * @param permissions the permissions that the user can see
     * @param hasMore     true if there are permissions for data that the user cannot read
     */
    public record State(String definition, boolean isApproved, List<Grant> permissions, boolean hasMore, List<Missing> missing) {
    }

    private final Users users;
    private final String solution;
    private final List<String> results;
    /** The inputs of each calculation. */
    private final List<String> inputs;

    WorkflowRights(Users users, NmmSettings settings) {
        this.users = users;
        this.solution = settings.solutionProfile();
        this.results = settings.resultProfiles();
        this.inputs = settings.inputProfiles();
    }

    private Grants grants(String name, String dataset) {
        return users.grants(User.ofWorkflow(name, null, false), dataset);
    }

    /**
     * The state of a workflow for a client, or null without a login. Then each workflow has all rights.
     *
     * @param definition null if the definition has an error
     */
    State state(String dataset, String name, String hash, Definition definition) {
        if (!users.hasLogin()) {
            return null;
        }
        var all = grants(name, dataset);
        var own = users.grants(dataset);
        boolean canSeeAll = users.has(Right.GRANT) || users.canReadAll(dataset);
        // A user must not learn the name of a secret profile or of a hidden authority here.
        var visible = all.grants().stream().filter(grant -> canSeeAll || own.permits(named(grant.profile()), named(grant.mas()), READ)).toList();
        return new State(hash, users.isApproved(dataset, name, hash), visible, visible.size() < all.grants().size(), definition == null ? List.of() : missing(all, definition, null));
    }

    boolean hasNoPermissions(String dataset, String name) {
        return grants(name, dataset).grants().isEmpty();
    }

    private static String named(String value) {
        return value.equals("*") ? null : value;
    }

    /**
     * Give an error if the workflow cannot do its steps.
     *
     * @param dataset the dataset with the definition. Its permissions also apply to a new study.
     * @param hash    the hash of the definition, or null for a run from a time before the permissions of workflows
     */
    void require(String dataset, Definition definition, String hash, Map<String, JsonNode> inputs) {
        if (!users.hasLogin()) {
            return;
        }
        var problem = problemOfApproval(dataset, definition.name(), hash);
        var missing = problem != null ? Stream.of(problem) : missing(grants(definition.name(), dataset), definition, inputs).stream().filter(Missing::isNecessary)
                .map(item -> (item.step() == null ? "" : "Step " + item.step() + ": ") + item.text());
        var texts = missing.toList();
        if (!texts.isEmpty()) {
            throw new VersionException(Code.FORBIDDEN, "The workflow " + definition.name() + " cannot start. " + String.join(" ", texts));
        }
    }

    /**
     * Examine the workflow again before each step. Thus a change of the permissions applies immediately.
     *
     * @return the problem, or null. It names no hidden data.
     */
    String problem(Work.Attempt attempt) {
        if (!users.hasLogin()) {
            return null;
        }
        var problem = problemOfApproval(attempt.source(), attempt.name(), attempt.hash());
        if (problem != null) {
            return problem;
        }
        var all = grants(attempt.name(), attempt.source());
        return all.grants().isEmpty() ? without(attempt.name()).text()
                : missing(all, attempt.step(), attempt.inputs()).stream().filter(Missing::isNecessary).map(Missing::text).findFirst().orElse(null);
    }

    private String problemOfApproval(String dataset, String name, String hash) {
        if (hash == null) {
            // An earlier version of the service started the run.
            return "This run started before the workflow had its own permissions. Start a new run.";
        }
        return users.isApproved(dataset, name, hash) ? null : "No administrator approved this version of the definition, or a different version has the approval now."
                + " An administrator can approve the present version on the page of the workflow.";
    }

    /** A text that cannot be an authority has no permission. */
    private static boolean permits(Grants all, String profile, String authority, Set<Operation> operations) {
        try {
            return all.permits(profile, authority, operations);
        } catch (VersionException e) {
            return false;
        }
    }

    private static Missing without(String name) {
        return new Missing(null, "The workflow " + name + " has no permissions in this dataset." + ASK, true);
    }

    /** @param inputs the values of the run, or null if nobody entered them */
    private List<Missing> missing(Grants all, Definition definition, Map<String, JsonNode> inputs) {
        return all.grants().isEmpty() ? List.of(without(definition.name())) : definition.steps().stream().flatMap(step -> missing(all, step, inputs).stream()).toList();
    }

    private List<Missing> missing(Grants all, Step step, Map<String, JsonNode> inputs) {
        var result = new ArrayList<Missing>();
        var authorities = inputs == null && Definition.isInput(step.authorities()) ? List.<String>of() : Definition.texts(step.authorities(), inputs);
        for (var profile : step.isModule() ? this.inputs : List.<String>of()) {
            if (!all.permits(profile, null, READ)) {
                result.add(new Missing(step.id(), "The workflow has no permission to read the profile " + profile + "." + ASK, true));
            }
        }
        // The person possibly entered the authority, and others can read this text. Thus it does not name it.
        if (authorities.stream().anyMatch(authority -> !permits(all, null, authority, READ))) {
            result.add(new Missing(step.id(), "The workflow has no permission to read the data of each authority of this step." + ASK, true));
        }
        if (Definition.savesData(step.task())) {
            var given = inputs == null && Definition.isInput(step.resultAuthority()) ? List.<String>of() : Definition.texts(step.resultAuthority(), inputs);
            var owner = !given.isEmpty() ? given.getFirst() : authorities.size() == 1 ? authorities.getFirst() : null;
            for (var profile : Stream.concat(Stream.of(solution), results.stream()).distinct().toList()) {
                if (!permits(all, profile, owner, CHANGE)) {
                    boolean isSolution = profile.equals(solution);
                    result.add(new Missing(step.id(), "The step saves its results in the profile " + profile + (isSolution ? "" : ", if the grid has connectivity nodes")
                            + ". The workflow has no permission to create, change and delete this data" + (owner == null ? "." : " for the authority of the result.") + ASK, isSolution));
                }
            }
        }
        return result;
    }
}
