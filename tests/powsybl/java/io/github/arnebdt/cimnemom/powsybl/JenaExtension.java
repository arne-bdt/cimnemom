package io.github.arnebdt.cimnemom.powsybl;

import org.apache.jena.sys.JenaSystem;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

/** Starts Apache Jena before each test class. If the threads of the tests load its classes in different sequences, they wait for each other without an end. */
public final class JenaExtension implements BeforeAllCallback {

    @Override
    public void beforeAll(ExtensionContext context) {
        JenaSystem.init();
    }
}
