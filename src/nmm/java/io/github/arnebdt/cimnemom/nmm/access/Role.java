package io.github.arnebdt.cimnemom.nmm.access;

import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/** The roles of the login server. A user can have more than one role. */
// [impl->dsn~roles~2]
public enum Role {
    MODEL_USER("model-user", EnumSet.of(Right.READ)),
    MODELER("modeler", EnumSet.of(Right.READ, Right.EDIT)),
    MODEL_MANAGER("model-manager", EnumSet.of(Right.READ, Right.EDIT, Right.APPROVE)),
    MODEL_ADMINISTRATOR("model-administrator", EnumSet.of(Right.READ, Right.CONFIGURE, Right.RULES, Right.GRANT));

    private final String id;
    private final Set<Right> rights;

    Role(String id, Set<Right> rights) {
        this.id = id;
        this.rights = rights;
    }

    /** The name in the login server. */
    public String id() {
        return id;
    }

    Set<Right> rights() {
        return rights;
    }

    boolean has(Right right) {
        return rights.contains(right);
    }

    static Optional<Role> of(String id) {
        return Stream.of(values()).filter(role -> role.id.equals(id)).findFirst();
    }
}
