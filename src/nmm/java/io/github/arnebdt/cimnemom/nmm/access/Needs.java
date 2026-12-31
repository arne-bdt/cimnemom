package io.github.arnebdt.cimnemom.nmm.access;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** The user needs one of these rights for the request. Without this annotation, the service rejects the request. */
// [impl->dsn~roles~2]
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface Needs {
    /** If the list is empty, each user of the login server can send the request. */
    Right[] value();

    /**
     * The name of this action in the security log. Without it, only a change that needs the right CONFIGURE, RULES, APPROVE or GRANT
     * is in the log.
     */
    // [impl->dsn~security-events~2]
    String action() default "";

    /** False if the request changes nothing although it is a POST, for example an examination. Then a success is not in the security log. */
    // [impl->dsn~security-events~2]
    boolean changes() default true;
}
