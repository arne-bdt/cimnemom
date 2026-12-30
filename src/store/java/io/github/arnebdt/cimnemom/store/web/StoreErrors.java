package io.github.arnebdt.cimnemom.store.web;

import io.github.arnebdt.cimnemom.data.Database.DatabaseException;
import io.github.arnebdt.cimnemom.store.Datasets;
import io.github.arnebdt.cimnemom.store.log.EventLog.MissingCopyException;
import io.github.arnebdt.cimnemom.store.log.EventLog.OutdatedException;
import io.github.arnebdt.cimnemom.store.query.QueryWatch;
import io.github.arnebdt.cimnemom.version.MissingGraphException;
import io.github.arnebdt.cimnemom.web.Errors;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** The errors that only the store has. */
// [impl->dsn~error-responses~1]
@RestControllerAdvice
class StoreErrors extends Errors {

    private static final Logger LOG = LoggerFactory.getLogger(StoreErrors.class);

    private final Datasets datasets;

    StoreErrors(Datasets datasets) {
        this.datasets = datasets;
    }

    @ExceptionHandler
    ResponseEntity<Object> violations(Validation.ViolationException e, HttpServletResponse response) {
        var problem = problem(HttpStatus.UNPROCESSABLE_CONTENT, "violations", e.getMessage());
        problem.setProperty("count", e.count());
        problem.setProperty("violations", e.violations());
        return send(problem, response, e);
    }

    // [impl->dsn~query-memory~1]
    @ExceptionHandler
    ResponseEntity<Object> memory(QueryWatch.MemoryException e, HttpServletResponse response) {
        return send(problem(HttpStatus.SERVICE_UNAVAILABLE, "memory", e.getMessage()), response, e);
    }

    @ExceptionHandler({OutdatedException.class, MissingCopyException.class})
    ResponseEntity<Object> busy(RuntimeException e, HttpServletResponse response) {
        return send(problem(HttpStatus.SERVICE_UNAVAILABLE, "busy", "Too many clients change the dataset. The change has no effect. Try again."),
                response, e);
    }

    /** For example, a different server deleted a snapshot that this server did not read. */
    // [impl->dsn~graph-files~3]
    @ExceptionHandler
    ResponseEntity<Object> missing(MissingGraphException e, HttpServletResponse response) {
        LOG.warn("The server calculates a graph again, because its complete copy is not in the database.", e);
        datasets.forgetMissing();
        return send(problem(HttpStatus.SERVICE_UNAVAILABLE, "busy", "The server must calculate a graph again. Try again."), response, e);
    }

    @ExceptionHandler
    ResponseEntity<Object> database(DatabaseException e, HttpServletResponse response) {
        LOG.error("Error in the database", e);
        if (e.isFull()) {
            // [impl->dsn~temporary-limits~1]
            return send(problem(HttpStatus.INSUFFICIENT_STORAGE, "no_space", "The disk of the database is full, thus the change has no effect. Tell the operator."), response, e);
        }
        return send(problem(HttpStatus.SERVICE_UNAVAILABLE, "database", "The database is not available. After a change, read the history before you try again."),
                response, e);
    }
}
