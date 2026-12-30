package io.github.arnebdt.cimnemom.nmm.workflow;

import io.github.arnebdt.cimnemom.data.Sql;
import io.github.arnebdt.cimnemom.data.Database.DatabaseException;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient.StoreException;
import io.github.arnebdt.cimnemom.nmm.validation.ValidationLog;
import io.github.arnebdt.cimnemom.nmm.validation.Validations.RulesException;
import io.github.arnebdt.cimnemom.nmm.workflow.Report.Kind;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.io.IOException;
import org.springframework.web.client.RestClientException;
import tools.jackson.core.JacksonException;

/** Finds the kind of a failure from its exception. */
// [impl->dsn~workflow-leases~2]
final class Failures {

    private Failures() {
    }

    /** The request of the engine got no answer from the store. The store possibly did it. */
    static boolean isWithoutAnswer(Throwable error) {
        return error instanceof RestClientException || error instanceof StoreException e && (e.status() == 502 || e.status() == 503 || e.status() == 504) || isBroken(error);
    }

    /** The database of this service can also give no answer after the commit. */
    static boolean isTemporary(Throwable error) {
        return isWithoutAnswer(error) || error instanceof DatabaseException e && Sql.isTemporary(e);
    }

    /** The connection ended during an answer. */
    private static boolean isBroken(Throwable error) {
        for (var cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof IOException) {
                return true;
            }
        }
        return false;
    }

    static boolean isOldAttempt(Throwable error) {
        return error instanceof StoreException e && e.status() == 409 && e.getMessage().contains("\"old_attempt\"");
    }

    static Report report(Exception error) {
        if (isWithoutAnswer(error)) {
            return Report.known(Kind.UNAVAILABLE, "The store does not answer.");
        }
        return switch (error) {
            // For example, the store could not read a dataset after a stop of the database.
            case StoreException e -> Report.failed(e.status() >= 500 ? Kind.INTERRUPTED : Kind.RESULT, e.detail());
            case RulesException e -> Report.failed(e.reports().stream().anyMatch(report -> report.hasError() || report.status() == ValidationLog.Status.FAILED) ? Kind.INTERRUPTED : Kind.RESULT,
                    e.getMessage());
            case VersionException e -> Report.failed(e.code() == Code.BUSY ? Kind.UNAVAILABLE : e.code() == Code.NOT_LOADED ? Kind.TECHNICAL : Kind.RESULT, e.getMessage());
            // A program stopped during its answer.
            case JacksonException _ -> Report.known(Kind.INTERRUPTED, "An answer was not complete.");
            default -> Report.failed(Kind.TECHNICAL, error.toString());
        };
    }
}
