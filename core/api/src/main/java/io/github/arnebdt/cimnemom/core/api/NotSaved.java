package io.github.arnebdt.cimnemom.core.api;

/** The save stopped, and the draft stays. The preview tells why. */
public final class NotSaved extends Exception {

    private final transient Preview preview;

    public NotSaved(String reason, Preview preview) {
        super(reason);
        this.preview = preview;
    }

    public Preview preview() {
        return preview;
    }
}
