package io.github.arnebdt.cimnemom.nmm.access;

import io.github.arnebdt.cimnemom.nmm.model.ExternalNames;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.ProfileCatalog;
import io.github.arnebdt.cimnemom.nmm.model.ProfileDescription;
import io.github.arnebdt.cimnemom.nmm.model.RuleSets;
import io.github.arnebdt.cimnemom.nmm.model.Schemas;
import io.github.arnebdt.cimnemom.nmm.model.TimeSlots;
import io.github.arnebdt.cimnemom.nmm.model.WorkflowTexts;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.web.Access.Operation;
import io.github.arnebdt.cimnemom.web.Access.Rule;
import io.github.arnebdt.cimnemom.web.Access;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * The permissions for the data of datasets, authorities and profiles.
 *
 * @param grants     each entry adds a permission. Without an entry, there is no permission.
 * @param rulesRoles the roles that also have the right RULES. The model administrator always has it, thus it is not in the list.
 */
// [impl->dsn~grants~5]
public record Grants(List<Grant> grants, List<String> rulesRoles) {

    static final String ANY = "*";
    private static final Pattern PROFILE = Pattern.compile("[A-Za-z0-9._-]+");
    private static final Set<Operation> EVERYTHING = EnumSet.allOf(Operation.class);
    private static final Set<Operation> ONLY_READ = EnumSet.of(Operation.READ);
    /** The graphs with the settings of a dataset. The rule sets have their own right. */
    private static final List<String> SETTINGS = List.of(Schemas.START + "**", ProfileCatalog.SHAPES + "**", ProfileDescription.START + "**",
            TimeSlots.GRAPH.getURI(), WorkflowTexts.GRAPH.getURI());
    private static final List<String> FACTS = List.of("cgmes:scenario", Part.CONTEXT.getURI());

    /** These grants apply until an administrator changes them. The roles limit the operations also. */
    static final Grants DEFAULT = new Grants(List.of(new Grant("role:" + Role.MODEL_USER.id(), ANY, ANY, ANY, ONLY_READ, false),
            new Grant("role:" + Role.MODELER.id(), ANY, ANY, ANY, EVERYTHING, false),
            new Grant("role:" + Role.MODEL_MANAGER.id(), ANY, ANY, ANY, EVERYTHING, true),
            new Grant("role:" + Role.MODEL_ADMINISTRATOR.id(), ANY, ANY, ANY, ONLY_READ, false)), List.of());

    /**
     * One permission.
     *
     * @param subject role:NAME, group:PATH or user:NAME
     * @param dataset    the name of the dataset, or a star for all. It also applies to the scenarios of the dataset.
     * @param mas        the authority, or a star for all
     * @param profile    the short name of the profile, or a star for all
     * @param approveOwn true if a user who approves changes can also approve the own changes of this data
     */
    public record Grant(String subject, String dataset, String mas, String profile, Set<Operation> operations, Boolean approveOwn) {

        public Grant {
            if (subject == null || !subject.matches("(?s)(role|group|user):.+") || subject.length() > 300) {
                throw invalid("The subject must have the form role:NAME, group:PATH or user:NAME, and not " + subject);
            }
            if (subject.startsWith("role:")) {
                role(subject.substring(5));
            }
            // A version from before the permissions for datasets has no value.
            dataset = dataset == null ? ANY : dataset.strip();
            if (dataset.isEmpty() || dataset.length() > 200) {
                throw invalid("The permission must contain the name of a dataset, or a star for all.");
            }
            mas = mas == null ? "" : mas.strip();
            if (!mas.equals(ANY)) {
                Part.owner(mas);
            }
            if (profile == null || !profile.equals(ANY) && !PROFILE.matcher(profile).matches()) {
                throw invalid("This is not the short name of a profile: " + profile);
            }
            if (operations == null || !operations.contains(Operation.READ)) {
                throw invalid("Each permission must contain the operation READ.");
            }
            operations = Set.copyOf(operations);
            approveOwn = approveOwn != null && approveOwn;
            if (approveOwn && operations.size() < 2) {
                throw invalid("A user who can only read data has no own changes to approve.");
            }
        }

        public boolean appliesTo(User user) {
            var name = subject.substring(subject.indexOf(':') + 1);
            return switch (subject.charAt(0)) {
                case 'r' -> user.roles().stream().anyMatch(role -> role.id().equals(name));
                case 'g' -> user.groups().contains(name);
                default -> name.equals(user.name());
            };
        }
    }

    public Grants {
        grants = grants == null ? List.of() : List.copyOf(grants);
        // A version from before this function has no value. Only the model administrator had the right then.
        // [impl->dsn~rules-right~2]
        rulesRoles = rulesRoles == null ? List.of() : rulesRoles.stream().map(Grants::role).filter(role -> !role.has(Right.RULES)).map(Role::id).distinct().sorted().toList();
    }

    private static Role role(String id) {
        return Role.of(id).orElseThrow(() -> invalid("There is no role " + id));
    }

    /** The right for the rule sets is the only right that an administrator can give to a role. */
    // [impl->dsn~rules-right~2]
    boolean permitsRules(User user) {
        return user.has(Right.RULES) || user.roles().stream().anyMatch(role -> rulesRoles.contains(role.id()));
    }

    private static VersionException invalid(String message) {
        return new VersionException(Code.INVALID, message);
    }

    /** The permissions of a user for one dataset. */
    // [impl->dsn~dataset-permissions~1]
    Grants of(User user, Supplier<String> dataset) {
        var own = grants.stream().filter(grant -> grant.appliesTo(user)).toList();
        // The search for the source of a scenario needs a request to the store. Most users do not need it.
        var name = own.stream().allMatch(grant -> grant.dataset().equals(ANY)) ? null : dataset.get();
        return new Grants(own.stream().filter(grant -> grant.dataset().equals(ANY) || grant.dataset().equalsIgnoreCase(name)).toList(), rulesRoles);
    }

    /**
     * Calculate the permissions for the names of the graphs. A name contains the profile and the authority. Thus the result is
     * correct for each version of each dataset.
     *
     * @param changes  the entries that also permit changes, for a user who is permitted to change data at all
     * @param internal the internal profiles. Only an entry with the name of such a profile permits a change of its data.
     */
    Access access(User user, Predicate<Grant> changes, List<String> internal) {
        if (user.isLocal()) {
            return Access.ALL;
        }
        if (!user.has(Right.READ)) {
            return Access.NONE;
        }
        if (grants.isEmpty() && !user.has(Right.CONFIGURE)) {
            // For this user, the dataset does not exist.
            return Access.NONE;
        }
        var rules = new ArrayList<Rule>();
        var settings = user.has(Right.CONFIGURE) ? EVERYTHING : ONLY_READ;
        SETTINGS.forEach(name -> rules.add(new Rule(name, List.of(), settings)));
        // [impl->dsn~rules-right~2]
        rules.add(new Rule(RuleSets.GRAPH.getURI(), List.of(), permitsRules(user) ? EVERYTHING : ONLY_READ));
        FACTS.forEach(name -> rules.add(new Rule(name, List.of(), ONLY_READ)));
        for (var grant : grants) {
            if (grant.appliesTo(user)) {
                var operations = changes.test(grant) ? grant.operations() : ONLY_READ;
                // The service itself writes the information about the data after each change.
                var infos = operations.size() > 1 ? EVERYTHING : ONLY_READ;
                for (var start : Part.STARTS) {
                    add(rules, start, grant, Part.INFOS.contains(start) ? infos : operations, internal);
                }
                // The name of a different system has the position of the profile.
                add(rules, ExternalNames.START, grant, operations, List.of());
                if (grant.mas().equals(ANY) && grant.profile().equals(ANY)) {
                    // Graphs without a profile and without an authority.
                    rules.add(new Rule("**", List.of("cgmes:**"), operations));
                }
            }
        }
        return new Access(rules);
    }

    private static void add(List<Rule> rules, String start, Grant grant, Set<Operation> operations, List<String> internal) {
        var name = start + grant.profile() + ":" + (grant.mas().equals(ANY) ? ANY : Part.owner(grant.mas()));
        boolean isLimited = grant.profile().equals(ANY) && operations.size() > 1 && !internal.isEmpty();
        var except = isLimited ? internal.stream().map(profile -> InternalProfiles.graphs(start, profile)).toList() : List.<String>of();
        rules.add(new Rule(name, except, operations));
        rules.add(new Rule(name + ":*", except, operations));
        if (isLimited) {
            rules.add(new Rule(name, List.of(), ONLY_READ));
            rules.add(new Rule(name + ":*", List.of(), ONLY_READ));
        }
    }
}
