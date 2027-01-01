package io.github.arnebdt.cimnemom.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.arnebdt.cimnemom.version.VersionException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Instant;
import java.util.Locale;
import org.apache.jena.query.QueryCancelledException;
import org.apache.jena.query.QueryException;
import org.apache.jena.riot.RiotException;
import org.apache.jena.update.UpdateException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.apache.catalina.connector.ClientAbortException;
import org.apache.tomcat.util.http.InvalidParameterException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** Makes a problem document (RFC 9457) for each error. Each service adds its own errors. */
// [impl->dsn~error-responses~1]
public abstract class Errors extends ResponseEntityExceptionHandler {

    private static final Logger LOG = LoggerFactory.getLogger(Errors.class);
    private static final int MAX_PROBLEMS = 100;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private record ProblemInFile(String file, String model, String message, Instant scenarioTime) {
    }

    @ExceptionHandler
    ResponseEntity<Object> version(VersionException e, HttpServletResponse response) {
        var status = switch (e.code()) {
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case INVALID, WRONG_PROFILE -> HttpStatus.BAD_REQUEST;
            case EXISTS, MERGE_CONFLICT, MODEL_CONFLICT, NOT_LOADED, IN_USE, OLD_ATTEMPT, IMPORT_BEFORE, LATER_TIME -> HttpStatus.CONFLICT;
            case PRECONDITION_FAILED -> HttpStatus.PRECONDITION_FAILED;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case TOO_LARGE -> HttpStatus.CONTENT_TOO_LARGE;
            case BUSY -> HttpStatus.SERVICE_UNAVAILABLE;
            case TOO_MANY -> HttpStatus.TOO_MANY_REQUESTS;
            case NO_SPACE -> HttpStatus.INSUFFICIENT_STORAGE;
        };
        var problem = problem(status, e.code().name().toLowerCase(Locale.ROOT), e.getMessage());
        if (!e.conflicts().isEmpty()) {
            problem.setProperty("conflicts", e.conflicts());
        }
        if (e.start() != null) {
            problem.setProperty("start", e.start());
        }
        if (!e.fileProblems().isEmpty()) {
            // [impl->dsn~import-problems~3]
            problem.setProperty("problemCount", e.fileProblems().size());
            problem.setProperty("problems", e.fileProblems().stream().limit(MAX_PROBLEMS).map(item ->
                    new ProblemInFile(item.file(), item.model(), item.code() == VersionException.Code.FORBIDDEN ? denied(item.message()) : visible(item.message()), item.scenarioTime())).toList());
            if (!e.profiles().isEmpty()) {
                problem.setProperty("profiles", e.profiles());
            }
        }
        return send(problem, response, e);
    }

    @ExceptionHandler
    ResponseEntity<Object> timeout(QueryCancelledException e, HttpServletResponse response) {
        return send(problem(HttpStatus.SERVICE_UNAVAILABLE, "timeout", "The query needs more time than the limit of the server."),
                response, e);
    }

    @ExceptionHandler({QueryException.class, RiotException.class, UpdateException.class})
    ResponseEntity<Object> syntax(RuntimeException e, HttpServletResponse response) {
        return send(problem(HttpStatus.BAD_REQUEST, "invalid", e.getMessage()), response, e);
    }

    /** The header Content-Type of the request is not correct. */
    @ExceptionHandler
    ResponseEntity<Object> mediaType(InvalidMediaTypeException e, HttpServletResponse response) {
        return send(problem(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "invalid", e.getMessage()), response, e);
    }

    /** For example, the request has more parameters than the limit. */
    @ExceptionHandler
    ResponseEntity<Object> parameters(InvalidParameterException e, HttpServletResponse response) {
        if (e.getErrorCode() == HttpStatus.CONTENT_TOO_LARGE.value()) {
            return send(problem(HttpStatus.CONTENT_TOO_LARGE, "too_large", "The form is larger than the limit of the server."), response, e);
        }
        return send(problem(HttpStatus.valueOf(e.getErrorCode()), "invalid", "The server cannot read the parameters. Possibly, there are too many."), response, e);
    }

    @ExceptionHandler
    ResponseEntity<Object> other(Exception e, HttpServletRequest request, HttpServletResponse response) {
        if (hasNoClient(e)) {
            LOG.info("The client ended {} {} before it got the complete answer.", request.getMethod(), request.getRequestURI());
        } else {
            LOG.error("Error in {} {}", request.getMethod(), request.getRequestURI(), e);
        }
        return send(problem(HttpStatus.INTERNAL_SERVER_ERROR, "internal", "The server has an internal error. See its log."), response, e);
    }

    /** For example, a user left the page. Spring and Tomcat use these exceptions only for the connection to the client, and not for other services. */
    private static boolean hasNoClient(Throwable e) {
        for (var cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof AsyncRequestNotUsableException || cause instanceof ClientAbortException) {
                return true;
            }
        }
        return false;
    }

    protected static ProblemDetail problem(HttpStatusCode status, String code, String detail) {
        var problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("code", code);
        return problem;
    }

    /** Remove data from a message that the user must not see. */
    protected String visible(String detail) {
        return detail;
    }

    /** Complete a message about a missing permission. */
    protected String denied(String detail) {
        return detail;
    }

    protected ResponseEntity<Object> send(ProblemDetail problem, HttpServletResponse response, Exception cause) {
        reset(response, cause);
        if (problem.getStatus() != HttpStatus.FORBIDDEN.value()) {
            problem.setDetail(visible(problem.getDetail()));
        }
        return ResponseEntity.status(problem.getStatus()).body(problem);
    }

    /** Prepare the response for an error message. */
    protected static void reset(HttpServletResponse response, Exception cause) {
        if (response.isCommitted()) {
            // The client has a part of the result. Break the connection. Then the client knows that data is missing.
            throw new IncompleteResponseException(cause);
        }
        response.resetBuffer();
        response.setHeader(HttpHeaders.ETAG, null);
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION, null);
        response.setContentType(null);
    }

    /** The reader of JSON hides the reason why it cannot read the body. */
    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException e, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof VersionException reason && request instanceof ServletWebRequest web) {
                return version(reason, web.getResponse());
            }
        }
        return super.handleHttpMessageNotReadable(e, headers, status, request);
    }

    @Override
    protected ResponseEntity<Object> createResponseEntity(Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        if (body instanceof ProblemDetail problem) {
            problem.setProperty("code", status.is4xxClientError() ? "invalid" : "internal");
        }
        return super.createResponseEntity(body, headers, status, request);
    }

    public static final class IncompleteResponseException extends RuntimeException {
        public IncompleteResponseException(Exception cause) {
            super(cause);
        }
    }
}
