package io.github.arnebdt.cimnemom.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class HeaderTextTest {

    private static void assertInvalid(org.assertj.core.api.ThrowableAssert.ThrowingCallable action, String message) {
        assertThatThrownBy(action).isInstanceOfSatisfying(VersionException.class, e -> assertThat(e.code()).isEqualTo(Code.INVALID))
                .hasMessageContaining(message);
    }

    /** The server would refuse the header without a message that a user understands. */
    // [utest->dsn~views~1]
    // [utest->dsn~graph-permissions~1]
    @Test
    void explainsThatAHeaderWouldBeTooLarge() {
        var many = Stream.generate(() -> "urn:" + UUID.randomUUID()).limit(12_000).toList();
        assertInvalid(() -> ViewHeader.encode(new ViewHeader.Content(null, many, null)), "Select fewer authorities");
        var access = new Access(many.stream().map(name -> new Access.Rule(name, List.of(), Set.of(Access.Operation.READ))).toList());
        assertInvalid(access::encode, "too many different permissions");
        var some = many.subList(0, 1000);
        assertThat(ViewHeader.decode(ViewHeader.encode(new ViewHeader.Content(null, some, null))).hidden()).isEqualTo(some);
    }

    /** 40 KB of a header can become many megabytes. */
    // [utest->dsn~views~1]
    @Test
    void aSmallHeaderCannotFillTheMemory() {
        var header = ViewHeader.encode(new ViewHeader.Content(null, null, "#".repeat(20_000_000)));
        assertThat(header.length()).isLessThan(40_000);
        assertInvalid(() -> ViewHeader.decode(header), "is too large");
    }

    // [utest->dsn~views~1]
    // [utest->dsn~graph-permissions~1]
    @Test
    void aHeaderWithoutContentIsIncorrect() {
        var nothing = HeaderText.encode(null, "");
        assertInvalid(() -> ViewHeader.decode(nothing), "is not correct");
        assertInvalid(() -> Access.decode(nothing), "is not correct");
    }
}
