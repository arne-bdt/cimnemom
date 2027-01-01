package io.github.arnebdt.cimnemom.core.api;

import java.io.InputStream;
import java.util.UUID;

/** Large files of the caller. They stay for a limited time, also after a restart. */
public interface Files {

    UUID put(String name, InputStream content);

    InputStream open(UUID file);
}
