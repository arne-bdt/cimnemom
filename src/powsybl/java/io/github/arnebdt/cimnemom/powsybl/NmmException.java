package io.github.arnebdt.cimnemom.powsybl;

import com.powsybl.commons.PowsyblException;

/** The service did not do the request. The message contains the reason that the service gave. */
public class NmmException extends PowsyblException {

    private final int status;

    NmmException(int status, String message) {
        super(message);
        this.status = status;
    }

    NmmException(String message, Throwable cause) {
        super(message, cause);
        this.status = 0;
    }

    /** The status of the HTTP answer, or 0 if there was no answer. The status 409 tells that the data changed after the calculation started. */
    public int status() {
        return status;
    }
}
