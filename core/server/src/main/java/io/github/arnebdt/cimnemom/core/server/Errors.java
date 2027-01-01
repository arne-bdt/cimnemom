package io.github.arnebdt.cimnemom.core.server;

import io.github.arnebdt.cimnemom.core.grid.Problem;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.context.request.async.AsyncRequestTimeoutException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import tools.jackson.core.JacksonException;

/** Each error is a code with values. Only the log contains the details of an error in the program. */
@RestControllerAdvice
class Errors {

    record Answer(String code, Map<String, String> values) {
    }

    private static final System.Logger LOG = System.getLogger(Errors.class.getName());
    private static final Map<String, HttpStatus> STATUS = Map.of("not-logged-in", HttpStatus.UNAUTHORIZED, "not-permitted", HttpStatus.FORBIDDEN, "too-large", HttpStatus.CONTENT_TOO_LARGE,
            "decide-first", HttpStatus.CONFLICT, "outdated-preview", HttpStatus.CONFLICT, "unsaved-change", HttpStatus.CONFLICT);

    private static ResponseEntity<Answer> answer(HttpStatusCode status, String code, Map<String, String> values) {
        return ResponseEntity.status(status).body(new Answer(code, values));
    }

    @ExceptionHandler
    ResponseEntity<Answer> problem(Problem e) {
        return answer(STATUS.getOrDefault(e.code(), HttpStatus.BAD_REQUEST), e.code(), e.values());
    }

    @ExceptionHandler
    ResponseEntity<Answer> absent(NoSuchElementException e) {
        LOG.log(System.Logger.Level.DEBUG, "Not found", e);
        return answer(HttpStatus.NOT_FOUND, "not-found", Map.of());
    }

    @ExceptionHandler
    ResponseEntity<Answer> wrongType(MethodArgumentTypeMismatchException e) {
        return answer(HttpStatus.BAD_REQUEST, "wrong-request", Map.of("field", e.getName()));
    }

    @ExceptionHandler
    ResponseEntity<Answer> absentParameter(MissingServletRequestParameterException e) {
        return answer(HttpStatus.BAD_REQUEST, "wrong-request", Map.of("field", e.getParameterName()));
    }

    @ExceptionHandler
    ResponseEntity<Answer> wrongJson(HttpMessageNotReadableException e) {
        var path = e.getCause() instanceof JacksonException json ? json.getPath() : List.<JacksonException.Reference>of();
        return answer(HttpStatus.BAD_REQUEST, "wrong-request",
                Map.of("field", path.stream().map(step -> step.getPropertyName() == null ? Integer.toString(step.getIndex()) : step.getPropertyName()).collect(Collectors.joining("."))));
    }

    /** The client of an answer without an end left, or the program stops. */
    @ExceptionHandler({AsyncRequestTimeoutException.class, AsyncRequestNotUsableException.class})
    void noClient() {
        // Nobody can read an answer.
    }

    @ExceptionHandler
    ResponseEntity<Answer> other(Exception e) {
        if (e instanceof ErrorResponse known) {
            return answer(known.getStatusCode(), known.getStatusCode().value() == 404 ? "not-found" : "wrong-request", Map.of());
        }
        LOG.log(System.Logger.Level.ERROR, "A request failed", e);
        return answer(HttpStatus.INTERNAL_SERVER_ERROR, "internal", Map.of());
    }
}
