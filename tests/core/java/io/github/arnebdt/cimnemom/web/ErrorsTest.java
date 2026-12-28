package io.github.arnebdt.cimnemom.web;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.arnebdt.cimnemom.version.VersionException;
import java.io.EOFException;
import java.io.IOException;
import java.util.Locale;
import org.apache.catalina.connector.ClientAbortException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;

@ExtendWith(OutputCaptureExtension.class)
class ErrorsTest {
    private final Errors errors = new Errors() { };

    // [utest->dsn~health~1]
    @Test
    void aClientThatEndsTheRequestIsNotAnError(CapturedOutput output) {
        var gone = new Errors.IncompleteResponseException(new AsyncRequestNotUsableException("The page is closed", new IOException("Broken pipe")));
        errors.other(gone, new MockHttpServletRequest("GET", "/a"), new MockHttpServletResponse());
        assertThat(output.getAll()).contains("The client ended GET /a").doesNotContain("ERROR", "Broken pipe");
    }

    // [utest->dsn~health~1]
    @Test
    void aClientThatDoesNotSendItsCompleteRequestIsNotAnError(CapturedOutput output) {
        errors.other(new ClientAbortException(new EOFException("Unexpected end")), new MockHttpServletRequest("POST", "/c"), new MockHttpServletResponse());
        assertThat(output.getAll()).contains("The client ended POST /c").doesNotContain("ERROR", "Unexpected end");
    }

    // [utest->dsn~health~1]
    @Test
    void aLostConnectionToADifferentServiceStaysAnError(CapturedOutput output) {
        errors.other(new IllegalStateException(new IOException("Broken pipe")), new MockHttpServletRequest("GET", "/b"), new MockHttpServletResponse());
        assertThat(output.getAll()).contains("ERROR", "Error in GET /b", "Broken pipe");
    }

    @Test
    void theCodeOfAnErrorDoesNotDependOnTheLanguageOfTheComputer() {
        var old = Locale.getDefault();
        Locale.setDefault(Locale.of("tr", "TR"));
        try {
            var error = new VersionException(VersionException.Code.INVALID, "x");
            assertThat(new Errors() { }.version(error, new MockHttpServletResponse()).getBody().toString()).contains("invalid");
        } finally {
            Locale.setDefault(old);
        }
    }
}
