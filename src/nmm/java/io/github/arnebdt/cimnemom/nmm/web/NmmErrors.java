package io.github.arnebdt.cimnemom.nmm.web;

import io.github.arnebdt.cimnemom.data.Database.DatabaseException;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient.StoreException;
import io.github.arnebdt.cimnemom.nmm.validation.ValidationLog;
import io.github.arnebdt.cimnemom.nmm.validation.Validations;
import io.github.arnebdt.cimnemom.nmm.workflow.Definition;
import io.github.arnebdt.cimnemom.web.Errors;
import jakarta.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.ResourceAccessException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.node.StringNode;

/** The errors that only the NMM service has. */
// [impl->dsn~error-responses~1]
@RestControllerAdvice
class NmmErrors extends Errors {

    private static final Logger LOG = LoggerFactory.getLogger(NmmErrors.class);

    private final Users users;

    NmmErrors(Users users) {
        this.users = users;
    }

    /** The client gets the message of the store. */
    @ExceptionHandler
    ResponseEntity<byte[]> store(StoreException e, HttpServletResponse response) {
        reset(response, e);
        var body = e.status() == HttpStatus.FORBIDDEN.value() ? withReason(e.body()) : users.visible(new String(e.body(), StandardCharsets.UTF_8)).getBytes(StandardCharsets.UTF_8);
        return ResponseEntity.status(e.status()).contentType(e.type()).body(body);
    }

    /** The store does not know the internal profiles. */
    private byte[] withReason(byte[] body) {
        try {
            if (JsonMapper.shared().readTree(body) instanceof ObjectNode problem && problem.get("detail") instanceof StringNode detail) {
                return JsonMapper.shared().writeValueAsBytes(problem.put("detail", users.withReason(detail.asString())));
            }
        } catch (JacksonException e) {
            // The client gets the answer without a change.
        }
        return body;
    }

    @Override
    protected ResponseEntity<Object> send(ProblemDetail problem, HttpServletResponse response, Exception cause) {
        if (problem.getStatus() == HttpStatus.FORBIDDEN.value()) {
            problem.setDetail(users.withReason(problem.getDetail()));
        }
        return super.send(problem, response, cause);
    }

    /** The commit exists beside the branch. Thus the user can read the data together with the reports. */
    @ExceptionHandler
    ResponseEntity<Object> rules(Validations.RulesException e, HttpServletResponse response) {
        var problem = problem(HttpStatus.UNPROCESSABLE_CONTENT, "rules", e.getMessage());
        problem.setProperty("commit", e.commit());
        problem.setProperty("validations", e.reports().stream().map(ValidationLog.Report::id).toList());
        return send(problem, response, e);
    }

    /** Each problem of a workflow has its step, thus a page can show all of them. */
    // [impl->dsn~workflow-definitions~1]
    @ExceptionHandler
    ResponseEntity<Object> workflow(Definition.ProblemsException e, HttpServletResponse response) {
        var problem = problem(HttpStatus.BAD_REQUEST, "invalid", e.getMessage());
        problem.setProperty("problems", e.problems());
        return send(problem, response, e);
    }

    @ExceptionHandler
    ResponseEntity<Object> database(DatabaseException e, HttpServletResponse response) {
        LOG.error("Error in the database", e);
        return send(problem(HttpStatus.SERVICE_UNAVAILABLE, "database", "The database is not available. After a change, read the history before you try again."), response, e);
    }

    @ExceptionHandler
    ResponseEntity<Object> connection(ResourceAccessException e, HttpServletResponse response) {
        LOG.error("The store does not answer", e);
        return send(problem(HttpStatus.BAD_GATEWAY, "store", "The store does not answer. After a change, read the history before you try again."),
                response, e);
    }

    @Override
    protected String denied(String detail) {
        return users.withReason(detail);
    }

    /** A message must not contain the names of data that the user cannot read. */
    // [impl->dsn~permission-enforcement~1]
    @Override
    protected String visible(String detail) {
        return users.visible(detail);
    }
}
