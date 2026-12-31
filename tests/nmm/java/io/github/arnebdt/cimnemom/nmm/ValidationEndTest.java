package io.github.arnebdt.cimnemom.nmm;

import io.github.arnebdt.cimnemom.data.Database.DatabaseException;
import io.github.arnebdt.cimnemom.nmm.validation.ValidationLog.Report;
import io.github.arnebdt.cimnemom.nmm.validation.ValidationLog;
import io.github.arnebdt.cimnemom.nmm.validation.Validations;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.SQLException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;

/** The database is absent at the end of a validation, or somebody deletes its data before the end. */
@ContextConfiguration(initializers = ValidationEndTest.Interrupted.class)
class ValidationEndTest extends ValidationTestBase {

    /** What occurs before the service writes the end of a validation, or null. */
    private static volatile Runnable beforeEnd;

    @Autowired
    private ValidationLog log;
    @Autowired
    private Validations validations;

    static final class Interrupted implements ApplicationContextInitializer<ConfigurableApplicationContext> {
        @Override
        public void initialize(ConfigurableApplicationContext context) {
            context.getBeanFactory().addBeanPostProcessor(new BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String name) {
                    return !(bean instanceof ValidationLog) ? bean : Proxy.newProxyInstance(ValidationLog.class.getClassLoader(), new Class<?>[] {ValidationLog.class}, (proxy, method, arguments) -> {
                        var action = beforeEnd;
                        if (action != null && arguments != null && Stream.of(arguments).anyMatch(item -> item instanceof Report report && report.status().isDone())) {
                            action.run();
                        }
                        try {
                            return method.invoke(bean, arguments);
                        } catch (InvocationTargetException e) {
                            throw e.getCause();
                        }
                    });
                }
            });
        }
    }

    @AfterEach
    void repair() {
        beforeEnd = null;
    }

    private void prepare() throws Exception {
        putShapes("names", NAMES);
        load(eq("good 1"));
        requireRules("{\"name\":\"names\",\"gate\":true,\"shapes\":[\"names\"],\"commit\":\"BACKGROUND\"}");
    }

    private void waitForEnd() throws Exception {
        var active = (Map<?, ?>) ReflectionTestUtils.getField(validations, "active");
        for (int i = 0; !active.isEmpty(); i++) {
            assertThat(i).isLessThan(400);
            Thread.sleep(25);
        }
    }

    private String gate() throws Exception {
        return json(send("GET", "/" + dataset + "/gates", null)).get("gates").get(0).get("status").asString();
    }

    // [utest->dsn~quality-gates~3]
    // [utest->dsn~validation-reports~3]
    @Test
    void anErrorOfTheDatabaseLeavesNoOpenValidation() throws Exception {
        prepare();
        beforeEnd = () -> {
            throw new DatabaseException(new SQLException("The connection broke.", "08006"));
        };
        assertThat(rename("main", "good 2").statusCode()).isEqualTo(201);
        waitForEnd();
        beforeEnd = null;
        assertThat(gate()).isEqualTo("NOT_EXAMINED");
        var lost = json(send("GET", "/" + dataset + "/validations?commit=" + head(), null)).get(0);
        assertThat(lost.get("status").asString()).isEqualTo("FAILED");
        assertThat(json(send("GET", "/" + dataset + "/validations/" + lost.get("id").asString(), null)).get("message").asString()).contains("Start the validation again.");
        // A later report counts, also if the first one stays open in the database.
        assertThat(send("POST", "/" + dataset + "/validations?rules=names" + mas(NORTH), "").statusCode()).isEqualTo(202);
        waitForEnd();
        assertThat(gate()).isEqualTo("PASSED");
    }

    // [utest->dsn~validation-reports~3]
    @Test
    void aDeletedReportDoesNotComeBack() throws Exception {
        prepare();
        var isAtEnd = new CountDownLatch(1);
        var isDeleted = new CountDownLatch(1);
        beforeEnd = () -> {
            isAtEnd.countDown();
            try {
                assertThat(isDeleted.await(30, TimeUnit.SECONDS)).isTrue();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        };
        var commit = UUID.fromString(id(rename("main", "good 2")));
        assertThat(isAtEnd.await(30, TimeUnit.SECONDS)).isTrue();
        assertThat(log.list(dataset, commit, 10)).hasSize(1);
        assertThat(send("DELETE", "/datasets/" + dataset, null).statusCode()).isBetween(200, 204);
        isDeleted.countDown();
        waitForEnd();
        assertThat(log.list(dataset, null, 10)).isEmpty();
    }

    // [utest->dsn~validation-reports~3]
    @Test
    void theDeletionOfADatasetStopsItsWaitingValidations() throws Exception {
        prepare();
        waitForEnd();
        var next = stopWorkers(validations);
        try {
            assertThat(rename("main", "good 2").statusCode()).isEqualTo(201);
            assertThat(log.list(dataset, UUID.fromString(head()), 10)).hasSize(1);
            assertThat(send("DELETE", "/datasets/" + dataset, null).statusCode()).isBetween(200, 204);
            assertThat((Map<?, ?>) ReflectionTestUtils.getField(validations, "waiting")).isEmpty();
        } finally {
            next.countDown();
        }
        waitForEnd();
        assertThat(log.list(dataset, null, 10)).isEmpty();
    }
}
