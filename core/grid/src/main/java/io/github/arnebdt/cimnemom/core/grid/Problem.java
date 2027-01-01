package io.github.arnebdt.cimnemom.core.grid;

import java.util.Map;

/** The caller must do something different. The page makes the sentence from the code and the values, in the language of the user. */
public final class Problem extends RuntimeException {

    private final String code;
    private final transient Map<String, String> values;

    public Problem(String code, Map<String, String> values) {
        super(code + " " + values);
        this.code = code;
        this.values = Map.copyOf(values);
    }

    public String code() {
        return code;
    }

    public Map<String, String> values() {
        return values;
    }
}
