package io.github.arnebdt.cimnemom.nmm.workflow;

import io.github.arnebdt.cimnemom.data.Database.DatabaseException;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient.StoreException;
import java.io.IOException;
import java.sql.SQLException;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;

/** The other tests of the workflows end connections at random points. This test does not depend on the time. */
// [utest->dsn~workflow-tasks~3]
class FailuresTest {

    private static StoreException store(int status) {
        return new StoreException(status, MediaType.APPLICATION_PROBLEM_JSON, "{}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    @Test
    void onlyAnErrorWithoutAnAnswerPermitsANewRequest() {
        for (int status : new int[] {502, 503, 504}) {
            assertThat(Failures.isTemporary(store(status))).as("status %d", status).isTrue();
        }
        for (int status : new int[] {400, 409, 500}) {
            assertThat(Failures.isTemporary(store(status))).as("status %d", status).isFalse();
        }
        assertThat(Failures.isTemporary(new IllegalStateException(new IOException("The connection ended.")))).isTrue();
        // 08006: the connection ended. 23505: the row exists.
        assertThat(Failures.isTemporary(new DatabaseException(new SQLException("lost", "08006")))).isTrue();
        assertThat(Failures.isTemporary(new DatabaseException(new SQLException("not unique", "23505")))).isFalse();
        assertThat(Failures.isTemporary(new IllegalStateException("incorrect"))).isFalse();
    }
}
