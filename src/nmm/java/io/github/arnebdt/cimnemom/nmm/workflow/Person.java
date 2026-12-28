package io.github.arnebdt.cimnemom.nmm.workflow;

import io.github.arnebdt.cimnemom.nmm.access.Role;
import io.github.arnebdt.cimnemom.nmm.access.User;
import java.util.List;
import java.util.stream.Collectors;

/** The person whose permissions a run uses. The run keeps the roles, because only the login server knows them. */
// [impl->dsn~workflow-rights~1]
record Person(String name, String displayName, List<String> roles, List<String> groups, boolean isLocal) {

    static Person of(User user) {
        return new Person(user.name(), user.displayName(), user.roles().stream().map(Enum::name).sorted().toList(), user.groups(), user.isLocal());
    }

    User user() {
        return new User(name, displayName, roles.stream().map(Role::valueOf).collect(Collectors.toSet()), groups, isLocal, false);
    }
}
