package io.github.arnebdt.cimnemom.core.store;

/** A different person saved since the merge. Merge again with the newest state. */
public final class OutdatedException extends Exception {

    private final transient State newest;

    OutdatedException(State newest) {
        super("The history has the change " + newest.number() + " now.");
        this.newest = newest;
    }

    public State newest() {
        return newest;
    }
}
