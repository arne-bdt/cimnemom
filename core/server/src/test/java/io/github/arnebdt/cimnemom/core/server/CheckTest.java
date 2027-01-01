package io.github.arnebdt.cimnemom.core.server;

import static io.github.arnebdt.cimnemom.core.server.TestSystem.DAY;
import static io.github.arnebdt.cimnemom.core.server.TestSystem.PART;
import static io.github.arnebdt.cimnemom.core.server.TestSystem.graph;
import static io.github.arnebdt.cimnemom.core.server.TestSystem.hours;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.core.api.Check;
import io.github.arnebdt.cimnemom.core.api.Finding;
import io.github.arnebdt.cimnemom.core.grid.NotSaved;
import io.github.arnebdt.cimnemom.core.grid.Preview;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** What the system does with the checks of components, also if a check is wrong. */
@Timeout(60)
class CheckTest {

    private TestSystem test;

    @BeforeEach
    void start(@TempDir Path folder) {
        test = TestSystem.start(folder);
    }

    @AfterEach
    void stop() {
        test.close();
    }

    private Preview preview(Check check) throws Exception {
        test.system().checks().add("test/check", check);
        var draft = test.system().grids("Ada").change(test.study());
        draft.replace(PART, DAY, graph("two"));
        return draft.preview();
    }

    private static List<String> codes(Preview preview) {
        return preview.checks().stream().flatMap(check -> check.findings().stream()).map(found -> found.finding().code()).toList();
    }

    @Test
    void thePreviewNamesACheckWithoutAFinding() throws Exception {
        var checks = preview((before, after) -> List.of()).checks();
        assertThat(checks).hasSize(1);
        assertThat(checks.getFirst().check()).isEqualTo("test/check");
        assertThat(checks.getFirst().findings()).isEmpty();
    }

    @Test
    void anErrorInACheckIsAFinding() throws Exception {
        assertThat(codes(preview((before, after) -> null))).containsExactly("check-failed");
        assertThat(codes(preview((before, after) -> {
            throw new StackOverflowError();
        }))).containsExactly("check-failed");
    }

    /** Each run needs a thread, thus a check that never ends gets only one. */
    @Test
    void aCheckThatOperatesTooLongDoesNotStartAgain() throws Exception {
        var starts = new AtomicInteger();
        var end = new CountDownLatch(1);
        Check check = (before, after) -> {
            starts.incrementAndGet();
            while (end.getCount() > 0) {
                Thread.onSpinWait();
            }
            return List.of();
        };
        assertThat(codes(preview(check))).containsExactly("check-failed");
        assertThat(codes(preview(check))).containsExactly("check-failed");
        assertThat(starts).hasValue(1);
        end.countDown();
        while (!codes(preview(check)).isEmpty()) {
            Thread.sleep(20);
        }
    }

    @Test
    void aFindingTellsItsTime() throws Exception {
        test.system().checks().add("test/check", (before, after) -> after.data().contains(null, null, null, TestSystem.node("bad")) ? List.of(new Finding("bad", Map.of(), List.of())) : List.of());
        var draft = test.system().grids("Ada").change(test.study());
        draft.replace(PART, hours(2, 3), graph("bad"));
        draft.replace(PART, hours(3, 5), graph("good"));
        draft.replace(PART, hours(6, 7), graph("bad"));
        draft.replace(PART, hours(7, 8), graph("bad"));
        assertThat(draft.preview().checks().getFirst().findings()).extracting(Preview.Found::period).containsExactly(hours(2, 3), hours(6, 8));
    }

    /** The administrator requires a check between the preview and the save, and the check is not there. */
    @Test
    void aNewRequirementAppliesImmediately() throws Exception {
        var draft = test.system().grids("Ada").change(test.study());
        draft.replace(PART, DAY, graph("two"));
        int seen = draft.preview().number();
        test.system().checks().require(Set.of("absent/check"));
        assertThatThrownBy(() -> draft.save("Two", seen)).isInstanceOf(NotSaved.class).hasMessage("required-check");
        assertThat(codes(draft.preview())).containsExactly("check-absent");
        test.system().checks().require(Set.of());
        assertThat(draft.save("Two", draft.preview().number())).isNotNull();
    }
}
