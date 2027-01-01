package io.github.arnebdt.cimnemom.web;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.State;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException.Conflict;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.sparql.core.Quad;

/**
 * What the user of one request can do with the graphs. A service that knows the user sends it to the store in an HTTP header.
 *
 * <p>A graph without a rule does not exist for the user, and the user cannot make it.
 *
 * @param rules the permissions, or null if the request has no limit
 */
// [impl->dsn~graph-permissions~1]
public record Access(List<Rule> rules) {

    /** The name of the HTTP header. */
    public static final String HEADER = "SPARQL-VC-Access";
    public static final Access ALL = new Access(null);
    public static final Access NONE = new Access(List.of());

    /** CREATE, UPDATE and DELETE apply to objects. An object is a subject in a graph. */
    public enum Operation {
        CREATE, READ, UPDATE, DELETE
    }

    /**
     * A permission for all graphs whose names agree with a pattern.
     *
     * @param graph  the pattern. A star agrees with all characters without the colon, and two stars agree with all characters.
     * @param except the patterns of graphs that the rule does not apply to
     */
    public record Rule(String graph, List<String> except, Set<Operation> operations) {
        public Rule {
            except = except == null ? List.of() : List.copyOf(except);
            operations = operations == null ? Set.of() : Set.copyOf(operations);
        }

        private boolean applies(String name) {
            return matches(graph, name) && except.stream().noneMatch(pattern -> matches(pattern, name));
        }
    }

    /** Test a name without a regular expression. Thus the time is always short. */
    static boolean matches(String pattern, String name) {
        return matches(pattern, 0, name, 0);
    }

    private static boolean matches(String pattern, int p, String name, int n) {
        for (; p < pattern.length(); p++, n++) {
            if (pattern.charAt(p) != '*') {
                if (n >= name.length() || name.charAt(n) != pattern.charAt(p)) {
                    return false;
                }
                continue;
            }
            boolean all = pattern.startsWith("**", p);
            int next = p + (all ? 2 : 1);
            for (int end = n; ; end++) {
                if (matches(pattern, next, name, end)) {
                    return true;
                }
                if (end == name.length() || !all && name.charAt(end) == ':') {
                    return false;
                }
            }
        }
        return n == name.length();
    }

    /**
     * The same permissions without some graphs.
     *
     * @param patterns the names of the graphs that then do not exist for the user
     */
    // [impl->dsn~internal-profiles~1]
    public Access without(List<String> patterns) {
        if (patterns.isEmpty()) {
            return this;
        }
        var all = isAll() ? List.of(new Rule("**", List.of(), EnumSet.allOf(Operation.class))) : rules;
        return new Access(all.stream().map(rule -> new Rule(rule.graph(), Stream.concat(rule.except().stream(), patterns.stream()).toList(), rule.operations())).toList());
    }

    @JsonIgnore
    public boolean isAll() {
        return rules == null;
    }

    private static String name(Node graph) {
        return graph == null || Quad.isDefaultGraph(graph) ? Commit.DEFAULT_GRAPH : graph.toString();
    }

    public Set<Operation> operations(String graph) {
        if (isAll()) {
            return EnumSet.allOf(Operation.class);
        }
        var result = EnumSet.noneOf(Operation.class);
        rules.stream().filter(rule -> rule.applies(graph)).forEach(rule -> result.addAll(rule.operations()));
        return result;
    }

    public boolean canRead(String graph) {
        return isAll() || rules.stream().anyMatch(rule -> rule.operations().contains(Operation.READ) && rule.applies(graph));
    }

    public boolean canRead(Node graph) {
        return isAll() || canRead(name(graph));
    }

    /** Tell if the user can read a graph whose name starts with these segments. */
    public boolean canReadSome(String start) {
        if (isAll()) {
            return true;
        }
        int segments = start.split(":", -1).length;
        return rules.stream().filter(rule -> rule.operations().contains(Operation.READ)).anyMatch(rule -> {
            var pattern = rule.graph().split(":", -1);
            boolean agrees = rule.graph().equals("**") || pattern.length > segments && matches(String.join(":", List.of(pattern).subList(0, segments)), start);
            return agrees
                    && rule.except().stream().noneMatch(except -> matches(except, start + ":"));
        });
    }

    /** The answer is the same if the graph does not exist. Thus it does not tell a secret. */
    public void requireRead(Node graph) {
        if (!canRead(graph)) {
            throw denied(graph);
        }
    }

    public static VersionException denied(Node graph) {
        return new VersionException(Code.FORBIDDEN, "You do not have the permission for the graph " + name(graph) + ".");
    }

    /** Stop a change of data that the user cannot read. The change can come from a different user, thus the message has no names. */
    public void requireRead(Changes changes) {
        if (!changes.graphs().keySet().stream().allMatch(this::canRead)) {
            throw new VersionException(Code.FORBIDDEN, "The change contains data that you do not have the permission for.");
        }
    }

    /** Stop changes that the user is not permitted to make. */
    public void check(State before, Changes changes) {
        if (isAll()) {
            return;
        }
        changes.graphs().forEach((name, change) -> {
            if (change.isEmpty()) {
                return;
            }
            var permitted = operations(name(name));
            if (!permitted.contains(Operation.READ)) {
                // The name can come from a different user.
                throw new VersionException(Code.FORBIDDEN, "The change contains data that you do not have the permission for.");
            }
            if (permitted.size() < Operation.values().length) {
                check(name, before.graph(name), change, permitted);
            }
        });
    }

    private static void check(Node name, Graph graph, io.github.arnebdt.cimnemom.version.GraphChange change, Set<Operation> permitted) {
        var added = new HashSet<Node>();
        change.additions().forEach(triple -> added.add(triple.getSubject()));
        var subjects = new HashSet<>(added);
        change.deletions().forEach(triple -> subjects.add(triple.getSubject()));
        for (var subject : subjects) {
            boolean isOld = graph.contains(subject, Node.ANY, Node.ANY);
            Operation needed;
            if (!isOld) {
                needed = Operation.CREATE;
            } else if (!added.contains(subject) && graph.stream(subject, Node.ANY, Node.ANY).allMatch(change.deletions()::contains)) {
                needed = Operation.DELETE;
            } else {
                needed = Operation.UPDATE;
            }
            if (!permitted.contains(needed)) {
                throw new VersionException(Code.FORBIDDEN, "You do not have the permission " + needed + " for the graph " + name(name) + ".");
            }
        }
    }

    /** The commit without the names of the graphs that the user cannot read. The numbers of the statements then also tell too much. */
    // [impl->dsn~commit-summary~1]
    public Commit visible(Commit commit) {
        return isAll() || commit == null || commit.graphs().stream().allMatch(this::canRead) ? commit
                : new Commit(commit.id(), commit.parents(), commit.time(), commit.author(), commit.message(),
                        commit.graphs().stream().filter(this::canRead).toList(), null, null,
                        commit.objects() == null ? null : commit.objects().stream().filter(count -> canRead(count.graph())).toList(), commit.reverts());
    }

    /** The changes without the graphs that the user cannot read. */
    public Changes visible(Changes changes) {
        if (isAll()) {
            return changes;
        }
        var result = new Changes();
        changes.graphs().forEach((name, change) -> {
            if (canRead(name)) {
                result.graphs().put(name, change);
            }
        });
        return result;
    }

    /** The error without the conflicts that the user cannot read. */
    public VersionException visible(VersionException error) {
        if (isAll() || error.conflicts().isEmpty()) {
            return error;
        }
        var visible = new ArrayList<Conflict>(error.conflicts());
        visible.removeIf(conflict -> !canRead(conflict.graph()));
        return visible.size() == error.conflicts().size() ? error : new VersionException(error.code(),
                "The versions have conflicts, also in data that you do not have the permission for.", visible);
    }

    public String encode() {
        return HeaderText.encode(this, "You have too many different permissions for one request.");
    }

    /** @param header the value of the header, or null if the service does not limit the request */
    public static Access decode(String header) {
        if (header == null) {
            return ALL;
        }
        var access = HeaderText.decode(HEADER, header, Access.class);
        // An incomplete header must not give all permissions.
        return access.rules() == null ? NONE : access;
    }
}
