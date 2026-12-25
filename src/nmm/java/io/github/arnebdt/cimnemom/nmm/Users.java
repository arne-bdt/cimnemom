package io.github.arnebdt.cimnemom.nmm;

import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.web.Access;
import io.github.arnebdt.cimnemom.web.Access.Operation;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.jena.graph.NodeFactory;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/** Tells who sent the request, and what this user can do. Work in the background has no user, and thus does not use this class. */
// [impl->dsn~permission-enforcement~1]
@Component
class Users {

    private static final Pattern GRAPH = Pattern.compile("cgmes:[A-Za-z0-9._:-]*[A-Za-z0-9_-]");

    private final LoginSettings settings;
    private final GrantLog grants;
    private final StoreClient store;

    Users(LoginSettings settings, GrantLog grants, StoreClient store) {
        this.settings = settings;
        this.grants = grants;
        this.store = store;
    }

    User current() {
        if (!settings.isEnabled()) {
            return User.LOCAL;
        }
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof User user) {
            return user;
        }
        throw new VersionException(Code.FORBIDDEN, "The request has no user.");
    }

    /** What the user can read. It contains no permission for a change. */
    Access forReading() {
        var user = current();
        return user.isLocal() ? Access.ALL : grants.newest().grants().access(user, false);
    }

    /** What the user can change in a branch. */
    Access forChange(String dataset, String branch) {
        var user = current();
        return user.isLocal() ? Access.ALL
                : grants.newest().grants().access(user, user.has(Right.EDIT) && (user.has(Right.APPROVE) || !isProtected(dataset, branch)));
    }

    boolean isProtected(String branch) {
        return settings.isEnabled() && settings.protectedBranches().contains(branch);
    }

    /** The protected branches of a dataset, or of all usual datasets. */
    List<String> protectedBranches(String dataset) {
        try {
            return settings.protectedBranches().stream().filter(branch -> dataset == null || isProtected(dataset, branch)).toList();
        } catch (StoreClient.StoreException e) {
            // The dataset or the branch does not exist.
            return settings.protectedBranches();
        }
    }

    /** A scenario is independent of the official data. Thus its branches need no approval. */
    private boolean isProtected(String dataset, String branch) {
        return isProtected(branch) && store.graphOrEmpty(dataset, store.head(dataset, branch), Scenarios.GRAPH).isEmpty();
    }

    /** A merge can also hide a change that somebody approves later. Thus the changes in the commit are not important here. */
    // [impl->dsn~protected-branches~1]
    void requireMerge(String dataset, String branch) {
        if (!current().has(Right.APPROVE) && isProtected(dataset, branch)) {
            throw new VersionException(Code.FORBIDDEN, "Only a model manager can merge into the protected branch " + branch + ".");
        }
    }

    /** The user can read each graph of the grid. */
    boolean canReadAll() {
        // No permission for a single authority or a single profile agrees with these names.
        var access = forReading();
        return Part.STARTS.stream().allMatch(start -> access.canRead(start + "?:?"));
    }

    void require(Right right, String action) {
        if (!current().has(right)) {
            throw new VersionException(Code.FORBIDDEN, "You do not have the right " + right + ", which is necessary to " + action + ".");
        }
    }

    /** The user cannot change the information about the data without the permission for all operations on this data. */
    void checkInfos(String dataset, String branch, Changes changes) {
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
    void requireAnyChange(String dataset, String branch, Iterable<String> graphs) {
        var access = forChange(dataset, branch);
        for (var graph : graphs) {
            if (access.operations(graph).size() < 2) {
                throw Access.denied(NodeFactory.createURI(graph));
            }
        }
    }

    /** Remove the names of data that the user cannot read from an error message. */
    String visible(String text) {
        return text == null || current().isLocal() ? text : visible(forReading(), text);
    }

    static String visible(Access access, String text) {
        return GRAPH.matcher(text).replaceAll(match -> Matcher.quoteReplacement(isVisible(access, match.group()) ? match.group() : "(data without permission)"));
    }

    private static boolean isVisible(Access access, String name) {
        return Part.isContextName(name) || access.canRead(name);
    }
}
