package io.github.arnebdt.cimnemom.web;

import io.github.arnebdt.cimnemom.version.VersionException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.jena.query.QueryCancelledException;
import org.apache.jena.query.QueryException;
import org.apache.jena.rdfpatch.PatchException;
import org.apache.jena.riot.RiotException;
import org.apache.jena.update.UpdateException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** Makes a problem document (RFC 9457) for each error. */
// [impl->dsn~error-responses~1]
@RestControllerAdvice
class Errors extends ResponseEntityExceptionHandler {

    private static final Logger LOG = LoggerFactory.getLogger(Errors.class);

    @ExceptionHandler
    ResponseEntity<Object> version(VersionException e, HttpServletResponse response) {
        var status = switch (e.code()) {
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case INVALID -> HttpStatus.BAD_REQUEST;
            case EXISTS, MERGE_CONFLICT, MODEL_CONFLICT -> HttpStatus.CONFLICT;
            case PRECONDITION_FAILED -> HttpStatus.PRECONDITION_FAILED;
            case TOO_LARGE -> HttpStatus.CONTENT_TOO_LARGE;
        };
        var problem = problem(status, e.code().name().toLowerCase(), e.getMessage());
        if (!e.conflicts().isEmpty()) {
            problem.setProperty("conflicts", e.conflicts());
        }
        return send(problem, response, e);
    }

    @ExceptionHandler
    ResponseEntity<Object> timeout(QueryCancelledException e, HttpServletResponse response) {
        return send(problem(HttpStatus.SERVICE_UNAVAILABLE, "timeout", "The query needs more time than the limit of the server."),
                response, e);
    }

    @ExceptionHandler
    ResponseEntity<Object> violations(Validation.ViolationException e, HttpServletResponse response) {
        var problem = problem(HttpStatus.UNPROCESSABLE_CONTENT, "violations", e.getMessage());
        problem.setProperty("count", e.count());
        problem.setProperty("violations", e.violations());
        return send(problem, response, e);
    }

    @ExceptionHandler({QueryException.class, RiotException.class, PatchException.class, UpdateException.class})
    ResponseEntity<Object> syntax(RuntimeException e, HttpServletResponse response) {
        return send(problem(HttpStatus.BAD_REQUEST, "invalid", e.getMessage()), response, e);
    }

    @ExceptionHandler
    ResponseEntity<Object> other(Exception e, HttpServletRequest request, HttpServletResponse response) {
        LOG.error("Error in {} {}", request.getMethod(), request.getRequestURI(), e);
        return send(problem(HttpStatus.INTERNAL_SERVER_ERROR, "internal", "The server has an internal error. See its log."), response, e);
    }

    private static ProblemDetail problem(HttpStatusCode status, String code, String detail) {
        var problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("code", code);
        return problem;
    }

    private static ResponseEntity<Object> send(ProblemDetail problem, HttpServletResponse response, Exception cause) {
        if (response.isCommitted()) {
            // The client has a part of the result. Break the connection. Then the client knows that data is missing.
            throw new IncompleteResponseException(cause);
        }
        response.resetBuffer();
        response.setHeader(HttpHeaders.ETAG, null);
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION, null);
        response.setContentType(null);
        return ResponseEntity.status(problem.getStatus()).body(problem);
    }

    @Override
    protected ResponseEntity<Object> createResponseEntity(Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        if (body instanceof ProblemDetail problem) {
            problem.setProperty("code", status.is4xxClientError() ? "invalid" : "internal");
        }
        return super.createResponseEntity(body, headers, status, request);
    }

    static final class IncompleteResponseException extends RuntimeException {
        IncompleteResponseException(Exception cause) {
            super(cause);
        }
    }
}
