package io.github.arnebdt.cimnemom.nmm;

import io.github.arnebdt.cimnemom.nmm.StoreClient.StoreException;
import io.github.arnebdt.cimnemom.web.Errors;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.ResourceAccessException;

/** The errors that only the NMM service has. */
// [impl->dsn~error-responses~1]
@RestControllerAdvice
class NmmErrors extends Errors {

    private static final Logger LOG = LoggerFactory.getLogger(NmmErrors.class);

    /** The client gets the message of the store. */
    @ExceptionHandler
    ResponseEntity<byte[]> store(StoreException e, HttpServletResponse response) {
        reset(response, e);
        return ResponseEntity.status(e.status()).contentType(e.type()).body(e.body());
    }

    /** The commit exists beside the branch. Thus the user can read the data together with the reports. */
    @ExceptionHandler
    ResponseEntity<Object> rules(Validations.RulesException e, HttpServletResponse response) {
        var problem = problem(HttpStatus.UNPROCESSABLE_CONTENT, "rules", e.getMessage());
        problem.setProperty("commit", e.commit());
        problem.setProperty("validations", e.reports().stream().map(ValidationLog.Report::id).toList());
        return send(problem, response, e);
    }

    @ExceptionHandler
    ResponseEntity<Object> connection(ResourceAccessException e, HttpServletResponse response) {
        LOG.error("The store does not answer", e);
        return send(problem(HttpStatus.BAD_GATEWAY, "store", "The store does not answer. After a change, read the history before you try again."),
                response, e);
    }
}
