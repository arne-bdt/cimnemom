package io.github.arnebdt.cimnemom.nmm.access;

import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.CimXml;
import io.github.arnebdt.cimnemom.nmm.model.RuleSets;
import io.github.arnebdt.cimnemom.nmm.model.Study;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.web.Access.Operation;
import io.github.arnebdt.cimnemom.web.Access;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.graph.NodeFactory;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.servlet.HandlerMapping;

/** Tells who sent the request, and what this user can do. Work in the background has no user, and thus does not use this class. */
// [impl->dsn~permission-enforcement~1]
@Component
public class Users {

    /** This text replaces the name of data that the user cannot read. */
    public static final String HIDDEN = "(data without permission)";
    /** The start of the name of a delivery archive in a permission. No dataset can have such a name. */
    public static final String ARCHIVE = "archive:";
    private static final Pattern GRAPH = Pattern.compile("cgmes:[A-Za-z0-9._:-]*[A-Za-z0-9_-]");

    private final LoginSettings settings;
    private final GrantLog grants;
    private final StoreClient store;
    private final DatasetSources sources;
    private final AutomaticMerges merges;
    private final InternalProfiles internal;

    public Users(LoginSettings settings, GrantLog grants, StoreClient store, DatasetSources sources, AutomaticMerges merges, InternalProfiles internal) {
        this.internal = internal;
        this.merges = merges;
        this.sources = sources;
        this.settings = settings;
        this.grants = grants;
        this.store = store;
    }

    public User current() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!settings.isEnabled()) {
            return authentication != null && authentication.getPrincipal() instanceof User user && user.isModule() ? user : User.LOCAL;
        }
        if (authentication != null && authentication.getPrincipal() instanceof User user) {
            return user;
        }
        throw new VersionException(Code.FORBIDDEN, "The request has no user.");
    }

    /** Test a right of the user. The newest version of the permissions applies, thus a change needs no new login. */
    // [impl->dsn~rules-right~2]
    public boolean has(Right right) {
        var user = current();
        // Only this right can come from the permissions. All other tests need no request to the database.
        return user.has(right) || right == Right.RULES && grants.newest().grants().permitsRules(user);
    }

    /** All rights of the user. */
    public Set<Right> rights() {
        return Stream.of(Right.values()).filter(this::has).collect(Collectors.toCollection(() -> EnumSet.noneOf(Right.class)));
    }

    /** Do an action in the background with the permissions of a user, and with no others. A new thread of the action does not have them. */
    // [impl->dsn~workflow-rights~3]
    public static <T> T callAs(User user, Callable<T> action) throws Exception {
        var before = SecurityContextHolder.getContext();
        try {
            SecurityContextHolder.setContext(new SecurityContextImpl(new User.Token(user, null)));
            return action.call();
        } finally {
            SecurityContextHolder.setContext(before);
        }
    }

    /**
     * The author of a report or of an entry in a list. A person can always read the own entries. But the work of a workflow can contain data
     * that the person who started it cannot read. Thus the entry names the two, and it belongs to nobody.
     */
    // [impl->dsn~workflow-rights~3]
    public String ownerOf(String author) {
        return current().nameWithWorkflow(author);
    }

    /** Test if an administrator approved this definition. An approval of the source also applies to the copy in a study. */
    // [impl->dsn~workflow-approval~2]
    public boolean isApproved(String dataset, String workflow, String definition) {
        var approvals = grants.newest().grants().approvals().stream().filter(approval -> approval.workflow().equals(workflow) && approval.definition().equals(definition)).toList();
        return !approvals.isEmpty() && (approvals.stream().anyMatch(approval -> approval.dataset().equalsIgnoreCase(dataset))
                || approvals.stream().map(Grants.Approval::dataset).anyMatch(name -> name.equalsIgnoreCase(source(dataset))));
    }

    /** The approval is a new version of the permissions. Thus the history shows who gave it. */
    // [impl->dsn~workflow-approval~2]
    public void approve(Grants.Approval approval) {
        var newest = grants.newest();
        grants.add(newest.number(), author(), newest.grants().approve(approval));
    }

    private String author() {
        return current().isLocal() ? "anonymous" : current().name();
    }

    /**
     * Remove the approvals for a dataset that somebody deletes. The hash of a supplied workflow is the same in each dataset. Thus a different
     * dataset with the same name would get the approval.
     */
    // [impl->dsn~workflow-approval~2]
    public void forgetApprovals(String dataset) {
        for (var newest = grants.newest(); !newest.grants().withoutApprovals(dataset).equals(newest.grants()); newest = grants.newest()) {
            try {
                grants.add(newest.number(), author(), newest.grants().withoutApprovals(dataset));
            } catch (VersionException e) {
                // An administrator changed the permissions at the same time. Then try again with the new version.
                if (e.code() != Code.PRECONDITION_FAILED) {
                    throw e;
                }
            }
        }
    }

    /** The user has a login name that the login server examined. */
    public boolean hasLogin() {
        return settings.isEnabled();
    }

    /** The permissions of the user for one dataset. */
    public Grants grants(String dataset) {
        return grants(current(), dataset);
    }

    /** The permissions of a different user, for example of a workflow, for one dataset. */
    public Grants grants(User user, String dataset) {
        return grants.newest().grants().of(user, () -> source(dataset));
    }

    /** The end of the token in the request, or null if there is no token. */
    public Instant end() {
        return SecurityContextHolder.getContext().getAuthentication() instanceof User.Token token ? token.end() : null;
    }

    /**
     * A study contains data of its source. Thus the permissions of the source apply, and the user cannot get more with a copy.
     *
     * @return null if nobody knows the source at this time. Then no permission for a single dataset applies.
     */
    // [impl->dsn~dataset-permissions~1]
    public String source(String dataset) {
        if (dataset == null) {
            return null;
        }
        var known = sources.get(dataset);
        if (known.isPresent()) {
            return known.get();
        }
        // An earlier version of this service made the dataset.
        try {
            var next = Study.source(store.graphOrEmpty(dataset, store.head(dataset, Selector.MAIN), Study.GRAPH));
            var source = next == null ? dataset : next.equalsIgnoreCase(dataset) ? null : source(next);
            if (source != null) {
                sources.add(dataset, source);
            }
            return source;
        } catch (StoreClient.StoreException e) {
            // The dataset does not exist, or it is not in memory.
            if (e.status() == 404 || e.status() == 409) {
                return null;
            }
            throw e;
        }
    }

    /** Test if the user can see that a dataset exists. */
    // [impl->dsn~dataset-permissions~1]
    public boolean canSee(String dataset) {
        var user = current();
        return user.isLocal() || user.has(Right.CONFIGURE) || !grants(dataset).grants().isEmpty();
    }

    /** What the user can read. It contains no permission for a change. */
    public Access forReading(String dataset) {
        return forReading(current(), dataset);
    }

    /** The same for a user without a request in this thread. */
    public Access forReading(User user, String dataset) {
        return limited(user, user.isLocal() ? Access.ALL : grants(user, dataset).access(user, grant -> false, internal.names()));
    }

    /**
     * What the user can read or change in a delivery archive. The permissions of datasets apply, and the name of the archive has the position of
     * the dataset.
     */
    // [impl->dsn~archive-permissions~1]
    public Access forArchive(String archive, boolean isChange) {
        var user = current();
        return limited(user, user.isLocal() ? Access.ALL : grants.newest().grants().of(user, () -> ARCHIVE + archive)
                .access(user, grant -> isChange && user.has(Right.EDIT), internal.names()));
    }

    /** Test if the user can see that a delivery archive exists. */
    // [impl->dsn~archive-permissions~1]
    public boolean canSeeArchive(String archive) {
        var user = current();
        return user.isLocal() || user.has(Right.CONFIGURE) || !grants.newest().grants().of(user, () -> ARCHIVE + archive).grants().isEmpty();
    }

    /** Test if the user can send some data to a delivery archive. */
    // [impl->dsn~archive-permissions~1]
    public boolean canSendTo(String archive) {
        var user = current();
        return user.isLocal() || user.has(Right.EDIT) && grants.newest().grants().of(user, () -> ARCHIVE + archive).grants().stream()
                .anyMatch(grant -> grant.operations().contains(Operation.CREATE));
    }

    /** A module never gets internal data, also if its user can read it. */
    // [impl->dsn~calculation-keys~5]
    private Access limited(User user, Access access) {
        return user.isModule() ? internal.hide(access, List.of()) : access;
    }

    /** What the user can change in a branch. A change that goes directly into a protected branch is also an approval of this change. */
    // [impl->dsn~own-approval~2]
    public Access forChange(String dataset, String branch) {
        return forChange(dataset, isProtected(dataset, branch), true);
    }

    /** What the user can merge into a branch. The method requireMerge examines who made the changes. */
    public Access forMerge(String dataset, String branch) {
        return forChange(dataset, isProtected(dataset, branch), false);
    }

    private Access forChange(String dataset, boolean isProtected, boolean isOwn) {
        var user = current();
        return limited(user, user.isLocal() ? Access.ALL : grants(dataset).access(user, grant ->
                user.has(Right.EDIT) && (!isProtected || user.has(Right.APPROVE) && (!isOwn || grant.approveOwn())), internal.names()));
    }

    /** Test if the user can change some data of a dataset. The store examines each change also. */
    // [impl->dsn~workflow-rights~3]
    public boolean canChangeSome(String dataset) {
        var user = current();
        return user.isLocal() || user.has(Right.EDIT) && grants(dataset).grants().stream().anyMatch(grant -> grant.operations().size() > 1);
    }

    /** What the user can change in a branch without protection. A preview changes nothing, thus it needs no approval. */
    // [impl->dsn~managed-revert~1]
    public Access forPreview(String dataset) {
        return forChange(dataset, false, true);
    }

    public boolean isProtected(String branch) {
        return settings.isEnabled() && settings.protectedBranches().contains(branch);
    }

    /** The protected branches of a dataset, or of all usual datasets. */
    public List<String> protectedBranches(String dataset) {
        try {
            return settings.protectedBranches().stream().filter(branch -> dataset == null || isProtected(dataset, branch)).toList();
        } catch (StoreClient.StoreException e) {
            // The dataset or the branch does not exist.
            return settings.protectedBranches();
        }
    }

    /** A study is independent of the official data. Thus its branches need no approval. */
    private boolean isProtected(String dataset, String branch) {
        return isProtected(branch) && store.graphOrEmpty(dataset, store.head(dataset, branch), Study.GRAPH).isEmpty();
    }

    /** A merge can also hide a change that somebody approves later. Thus the changes in the commit are not important here. */
    // [impl->dsn~protected-branches~1]
    public void requireMerge(String dataset, String branch) {
        if (!current().has(Right.APPROVE) && isProtected(dataset, branch)) {
            throw new VersionException(Code.FORBIDDEN, "Only a model manager can merge into the protected branch " + branch + ".");
        }
    }

    /**
     * Examine who made the changes that a merge brings into a protected branch.
     *
     * @param into the newest commit of the branch
     * @param from the commit that the merge adds to it
     */
    // [impl->dsn~own-approval~2]
    public void requireApproval(String dataset, String branch, UUID into, UUID from) {
        var user = current();
        if (user.isLocal() || !isProtected(dataset, branch)) {
            return;
        }
        var access = forChange(dataset, true, true);
        for (var commit : store.commitsSince(dataset, from, into, user.name())) {
            if (commit.parents().size() > 1) {
                if (!merges.contains(commit.id())) {
                    // The user calculated this merge. It can leave out changes, and no graph shows this.
                    requireAllApproval(dataset, "approve your own merge " + commit.id());
                }
                continue;
            }
            // The commit tells no operations. Thus the user needs all of them.
            if (commit.graphs().stream().anyMatch(graph -> access.operations(graph).size() < Operation.values().length)) {
                throw new VersionException(Code.FORBIDDEN, "The change contains your own commit " + commit.id()
                        + ". You do not have the permission to approve your own changes of this data. A different model manager must approve it.");
            }
        }
    }

    /**
     * The user can make a protected branch only if no other person must approve its content.
     *
     * @param from the start of the branch
     */
    // [impl->dsn~own-approval~2]
    // [impl->dsn~rules-right~2]
    public void requireNewProtected(String dataset, String branch, UUID from) {
        require(Right.APPROVE, "make the protected branch " + branch);
        requireAllApproval(dataset, "make the protected branch " + branch);
        if (!has(Right.RULES) && !CimXml.isEqual(store.graphOrEmpty(dataset, from, RuleSets.GRAPH),
                store.graphOrEmpty(dataset, store.head(dataset, Selector.MAIN), RuleSets.GRAPH))) {
            // An old commit can contain rule sets that somebody replaced.
            require(Right.RULES, "make a protected branch with rule sets that are different from those of the branch " + Selector.MAIN);
        }
    }

    /** A client that merges itself can also leave out changes. No graph of the commit then shows this. */
    // [impl->dsn~own-approval~2]
    public void requireOwnMerge(String dataset, String branch) {
        if (isProtected(dataset, branch)) {
            requireAllApproval(dataset, "merge your own result into the protected branch " + branch);
        }
    }

    private void requireAllApproval(String dataset, String action) {
        var access = forChange(dataset, true, true);
        // No permission for a single profile agrees with the first name. A permission for all profiles does not agree with the others.
        var profiles = Stream.concat(Stream.of("?"), internal.names().stream()).toList();
        if (!current().isLocal() && !Part.STARTS.stream().allMatch(start -> profiles.stream().allMatch(profile -> access.operations(start + profile + ":?").size() == Operation.values().length))) {
            throw new VersionException(Code.FORBIDDEN, "To " + action + ", you need the permission to approve your own changes of all data."
                    + (internal.names().isEmpty() ? "" : " This includes a permission for each internal profile: " + String.join(", ", internal.names()) + "."));
        }
    }

    /** The user can read each graph of the grid. */
    public boolean canReadAll(String dataset) {
        // No permission for a single authority or a single profile agrees with these names.
        var access = forReading(dataset);
        return Part.STARTS.stream().allMatch(start -> access.canRead(start + "?:?"));
    }

    public void require(Right right, String action) {
        if (!has(right)) {
            throw new VersionException(Code.FORBIDDEN, "You do not have the right " + right + ", which is necessary to " + action + ".");
        }
    }

    /** The user cannot change the information about the data without the permission for all operations on this data. */
    public void checkInfos(String dataset, String branch, Changes changes) {
        if (current().isLocal() || changes.graphs().keySet().stream().noneMatch(name -> Part.INFOS.stream().anyMatch(name.toString()::startsWith))) {
            return;
        }
        var access = forChange(dataset, branch);
        changes.graphs().keySet().stream().filter(name -> Part.INFOS.stream().anyMatch(name.toString()::startsWith)).forEach(name -> {
            var data = name.toString().replaceFirst("-info:", ":");
            if (access.operations(data).size() < Operation.values().length) {
                throw Access.denied(name);
            }
        });
    }

    /** A user who imports a model needs a permission for its data, also if the import changes nothing. */
    public void requireAnyChange(String dataset, String branch, Iterable<String> graphs) {
        var access = forChange(dataset, branch);
        for (var graph : graphs) {
            if (access.operations(graph).size() < 2) {
                throw Access.denied(NodeFactory.createURI(graph));
            }
        }
    }

    /** If a permission for all profiles is not sufficient, the usual message does not tell the reason. */
    // [impl->dsn~grants~6]
    public String withReason(String text) {
        if (text == null || current().isLocal() || internal.names().isEmpty()) {
            return text;
        }
        // Without the right to read, the usual message is correct.
        var access = forReading(requested());
        var profile = GRAPH.matcher(text).results().map(match -> NodeFactory.createURI(match.group())).filter(access::canRead).flatMap(graph -> Part.of(graph).stream())
                .map(Part::profile).filter(internal::contains).findFirst().orElse(null);
        return profile == null ? text : text + " The profile " + profile + " is internal. Only a permission that names this profile permits a change of its data.";
    }

    /**
     * Test if the user can read a report of a validation. The results contain names and values of the data. Thus the user needs the
     * permission to read all of it.
     *
     * @param data the names of the graphs that the validation read
     */
    // [impl->dsn~permission-enforcement~1]
    public boolean canReadReport(String dataset, Access access, List<String> data, String author) {
        if (data == null || data.isEmpty()) {
            // The report does not tell its data, for example before its start or after an error.
            return canReadAll(dataset) || Objects.equals(author, current().name());
        }
        return data.stream().allMatch(access::canRead);
    }

    /** Remove the names of data that the user cannot read from an error message. */
    public String visible(String text) {
        return text == null || current().isLocal() ? text : visible(forReading(requested()), text);
    }

    /** The dataset in the address of the request, or null. */
    public static String requested() {
        var attributes = RequestContextHolder.getRequestAttributes();
        return attributes != null && attributes.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE, RequestAttributes.SCOPE_REQUEST) instanceof Map<?, ?> variables
                && variables.get("dataset") instanceof String dataset ? dataset : null;
    }

    public static String visible(Access access, String text) {
        return GRAPH.matcher(text).replaceAll(match -> Matcher.quoteReplacement(isVisible(access, match.group()) ? match.group() : HIDDEN));
    }

    private static boolean isVisible(Access access, String name) {
        return Part.isContextName(name) || access.canRead(name);
    }
}
