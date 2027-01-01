package io.github.arnebdt.cimnemom.core.api;

/** An optional solution in the folder "components". The start finds it with the Java ServiceLoader. */
public interface Component {

    /** The name of its folder. */
    String name();

    void start(Host host);
}
