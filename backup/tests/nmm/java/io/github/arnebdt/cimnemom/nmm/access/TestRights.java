package io.github.arnebdt.cimnemom.nmm.access;

import java.util.List;

/** Gives a role more rights for one test. No role of the product has the right CONFIGURE without the right RULES. */
public final class TestRights implements AutoCloseable {

    private final Role role;
    private final List<Right> added;

    private TestRights(Role role, List<Right> added) {
        this.role = role;
        this.added = added;
    }

    public static TestRights add(Role role, Right... rights) {
        var added = List.of(rights).stream().filter(right -> !role.rights().contains(right)).toList();
        role.rights().addAll(added);
        return new TestRights(role, added);
    }

    @Override
    public void close() {
        added.forEach(role.rights()::remove);
    }
}
