package io.github.arnebdt.cimnemom.nmm;

import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.web.Access;
import io.github.arnebdt.cimnemom.web.Access.Operation;
import io.github.arnebdt.cimnemom.web.Access.Rule;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The permissions for the data of authorities and profiles. They apply to all datasets.
 *
 * @param grants     each entry adds a permission. Without an entry, there is no permission.
 * @param restricted the short names of profiles that "all profiles" does not include
 */
// [impl->dsn~grants~1]
record Grants(List<Grant> grants, List<String> restricted) {

    static final String ANY = "*";
    private static final Pattern PROFILE = Pattern.compile("[A-Za-z0-9._-]+");
    private static final Set<Operation> EVERYTHING = EnumSet.allOf(Operation.class);
    private static final Set<Operation> ONLY_READ = EnumSet.of(Operation.READ);
    /** The graphs with the settings of a dataset. */
    private static final List<String> SETTINGS = List.of(Schemas.START + "**", ProfileCatalog.SHAPES + "**", ProfileDescription.START + "**",
            RuleSets.GRAPH.getURI(), TimeSlots.GRAPH.getURI());
    private static final List<String> FACTS = List.of("cgmes:scenario", Part.CONTEXT.getURI());

    /** These grants apply until an administrator changes them. The roles limit the operations also. */
    static final Grants DEFAULT = new Grants(List.of(new Grant("role:" + Role.MODEL_USER.id(), ANY, ANY, ONLY_READ),
            new Grant("role:" + Role.MODELER.id(), ANY, ANY, EVERYTHING), new Grant("role:" + Role.MODEL_MANAGER.id(), ANY, ANY, EVERYTHING),
            new Grant("role:" + Role.MODEL_ADMINISTRATOR.id(), ANY, ANY, ONLY_READ)), List.of());

    /**
     * One permission.
     *
     * @param subject role:NAME, group:PATH or user:NAME
     * @param mas     the authority, or a star for all
     * @param profile the short name of the profile, or a star for all profiles that are not restricted
     */
    record Grant(String subject, String mas, String profile, Set<Operation> operations) {

        Grant {
            if (subject == null || !subject.matches("(?s)(role|group|user):.+") || subject.length() > 300) {
                throw invalid("The subject must have the form role:NAME, group:PATH or user:NAME, and not " + subject);
            }
            if (subject.startsWith("role:") && Role.of(subject.substring(5)).isEmpty()) {
                throw invalid("There is no role " + subject.substring(5));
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
        }

        boolean appliesTo(User user) {
            var name = subject.substring(subject.indexOf(':') + 1);
            return switch (subject.charAt(0)) {
                case 'r' -> user.roles().stream().anyMatch(role -> role.id().equals(name));
                case 'g' -> user.groups().contains(name);
                default -> name.equals(user.name());
            };
        }
    }

    Grants {
        grants = grants == null ? List.of() : List.copyOf(grants);
        restricted = restricted == null ? List.of() : restricted.stream().distinct().sorted().toList();
        restricted.stream().filter(name -> !PROFILE.matcher(name).matches()).findFirst().ifPresent(name -> {
            throw invalid("This is not the short name of a profile: " + name);
        });
    }

    private static VersionException invalid(String message) {
        return new VersionException(Code.INVALID, message);
    }

    /**
     * Calculate the permissions for the names of the graphs. A name contains the profile and the authority. Thus the result is
     * correct for each version of each dataset.
     *
     * @param canEdit true if the user is permitted to change data at all
     */
    Access access(User user, boolean canEdit) {
        if (user.isLocal()) {
            return Access.ALL;
        }
        if (!user.has(Right.READ)) {
            return Access.NONE;
        }
        var rules = new ArrayList<Rule>();
        var settings = user.has(Right.CONFIGURE) ? EVERYTHING : ONLY_READ;
        SETTINGS.forEach(name -> rules.add(new Rule(name, List.of(), settings)));
        FACTS.forEach(name -> rules.add(new Rule(name, List.of(), ONLY_READ)));
        for (var grant : grants) {
            if (grant.appliesTo(user)) {
                var operations = canEdit ? grant.operations() : ONLY_READ;
                // The service itself writes the information about the data after each change.
                var infos = operations.size() > 1 ? EVERYTHING : ONLY_READ;
                for (var start : Part.STARTS) {
                    add(rules, start, grant, Part.INFOS.contains(start) ? infos : operations);
                }
                if (grant.mas().equals(ANY) && grant.profile().equals(ANY)) {
                    // Graphs without a profile and without an authority.
                    rules.add(new Rule("**", List.of("cgmes:**"), operations));
                }
            }
        }
        return new Access(rules);
    }

    private void add(List<Rule> rules, String start, Grant grant, Set<Operation> operations) {
        var except = grant.profile().equals(ANY) ? restricted.stream().map(name -> start + name + ":**").toList() : List.<String>of();
        var name = start + grant.profile() + ":" + (grant.mas().equals(ANY) ? ANY : Part.owner(grant.mas()));
        rules.add(new Rule(name, except, operations));
        rules.add(new Rule(name + ":*", except, operations));
    }
}
