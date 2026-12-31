package io.github.arnebdt.cimnemom.powsybl;

import org.apache.jena.sys.JenaSystem;
import org.junit.jupiter.api.extension.Extension;

/**
 * Starts Apache Jena before all test classes. JUnit makes one object of this class before the threads of the tests start.
 *
 * <p>Jena 6.4 tells that its start is complete while it still operates. A second thread then continues too early, and the two threads can wait for
 * each other without an end. Thus only one thread can start Jena.
 */
public final class JenaExtension implements Extension {

    static {
        JenaSystem.init();
    }
}
