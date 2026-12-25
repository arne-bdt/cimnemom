package io.github.arnebdt.cimnemom.nmm;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** The user needs one of these rights for the request. Without this annotation, the service rejects the request. */
// [impl->dsn~roles~1]
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@interface Needs {
    /** If the list is empty, each user of the login server can send the request. */
    Right[] value();
}
