package io.github.arnebdt.cimnemom.core.store;

/** The database or the folder for files does not operate. After an unsuccessful save, repeat it with the same identifier to know if it succeeded. */
public final class StoreException extends RuntimeException {

    StoreException(String message, Throwable cause) {
        super(message, cause);
    }
}
