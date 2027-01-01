package io.github.arnebdt.cimnemom.core.grid;

/** The save stopped, and the draft stays. The message is the code of the reason, and the preview tells more. */
public final class NotSaved extends Exception {

    private final transient Preview preview;

    NotSaved(String reason, Preview preview) {
        super(reason);
        this.preview = preview;
    }

    public Preview preview() {
        return preview;
    }
}
