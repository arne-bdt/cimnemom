package io.github.arnebdt.cimnemom.nmm.web;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** A client that reads a long history must not keep it in the memory of the service. */
// [utest->dsn~workflow-events~1]
class SharedPartsTest {

    @Test
    void clientsShareOnlyTheirFirstPart() throws Exception {
        var reads = new ArrayList<Long>();
        var parts = new SharedParts<>(position -> {
            reads.add(position);
            return new Object();
        });
        var one = parts.from(7);
        var two = parts.from(7);
        assertThat(one.read(7)).isSameAs(two.read(7));
        assertThat(reads).containsExactly(7L);
        assertThat(one.read(8)).isNotSameAs(two.read(8));
        assertThat(parts.from(3).read(3)).isNotNull();
        assertThat(reads).containsExactly(7L, 8L, 8L, 3L);
    }

    @Test
    void aClientKeepsNoOldPart() throws Exception {
        // The service examines the clients again and again, and it forgets the common parts of an earlier examination.
        var reader = new SharedParts<>(position -> new byte[1000]).from(0);
        List<WeakReference<byte[]>> old = new ArrayList<>();
        for (int position = 0; position < 100; position++) {
            old.add(new WeakReference<>(reader.read(position)));
        }
        for (int i = 0; old.stream().anyMatch(part -> part.get() != null); i++) {
            assertThat(i).as("The reader keeps %d parts.", old.stream().filter(part -> part.get() != null).count()).isLessThan(100);
            System.gc();
            Thread.sleep(20);
        }
        assertThat(reader.read(100)).hasSize(1000);
    }

    @Test
    void aProblemOccursAgainForEachClient() throws Exception {
        var turn = new AtomicInteger();
        var parts = new SharedParts<String>(position -> {
            if (turn.getAndIncrement() == 0) {
                throw new IllegalStateException("away");
            }
            return "part";
        });
        var reader = parts.from(1);
        assertThatThrownBy(() -> reader.read(1)).hasMessageContaining("away");
        // The next examination makes new parts.
        assertThat(new SharedParts<>(position -> "part").from(1).read(1)).isEqualTo("part");
        assertThat(reader.read(1)).isEqualTo("part");
    }
}
