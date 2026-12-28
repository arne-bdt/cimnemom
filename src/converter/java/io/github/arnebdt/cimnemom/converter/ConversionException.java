package io.github.arnebdt.cimnemom.converter;

/** The converter cannot convert a file. It then writes no file. */
public class ConversionException extends RuntimeException {
    private final Rule rule;
    private final String file;

    ConversionException(Rule rule, String file, String message) {
        this(rule, file, message, null);
    }

    ConversionException(Rule rule, String file, String message, Throwable cause) {
        super(file + ": " + message + (rule == null ? "" : " (rule " + rule + ")"), cause);
        this.rule = rule;
        this.file = file;
    }

    /** @return the rule that stopped the conversion, or null for a damaged file */
    public Rule rule() {
        return rule;
    }

    public String file() {
        return file;
    }

    /** @return true if the file is correct, but its profile is not a part of the converter */
    public boolean isUnsupportedProfile() {
        return rule == Rule.H8;
    }
}
