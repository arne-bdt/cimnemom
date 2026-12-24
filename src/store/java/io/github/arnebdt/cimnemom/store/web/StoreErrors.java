package io.github.arnebdt.cimnemom.store.web;

import io.github.arnebdt.cimnemom.data.Database.DatabaseException;
import io.github.arnebdt.cimnemom.store.log.EventLog.OutdatedException;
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

    @ExceptionHandler
    ResponseEntity<Object> violations(Validation.ViolationException e, HttpServletResponse response) {
        var problem = problem(HttpStatus.UNPROCESSABLE_CONTENT, "violations", e.getMessage());
        problem.setProperty("count", e.count());
        problem.setProperty("violations", e.violations());
        return send(problem, response, e);
    }

    @ExceptionHandler
    ResponseEntity<Object> busy(OutdatedException e, HttpServletResponse response) {
        return send(problem(HttpStatus.SERVICE_UNAVAILABLE, "busy", "Too many clients change the dataset. The change has no effect. Try again."),
                response, e);
    }

    @ExceptionHandler
    ResponseEntity<Object> database(DatabaseException e, HttpServletResponse response) {
        LOG.error("Error in the database", e);
        return send(problem(HttpStatus.SERVICE_UNAVAILABLE, "database", "The database is not available. After a change, read the history before you try again."),
                response, e);
    }
}
