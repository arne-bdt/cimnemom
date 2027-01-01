package io.github.arnebdt.cimnemom.nmm.workflow;

import io.github.arnebdt.cimnemom.nmm.access.User;

/** The person who started or continued a run. The run uses nothing of the permissions of this person. */
// [impl->dsn~workflow-rights~3]
record Person(String name, String displayName, boolean isLocal) {

    static Person of(User user) {
        return new Person(user.name(), user.displayName(), user.isLocal());
    }
}
