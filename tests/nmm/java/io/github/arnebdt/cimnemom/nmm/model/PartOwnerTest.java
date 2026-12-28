package io.github.arnebdt.cimnemom.nmm.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class PartOwnerTest {

    @Test
    void theEndOfTheIriIsNotAPartOfTheOwner() {
        assertThat(Part.owner("http://belgovia.bo/CGMES/#:")).isEqualTo("belgovia.bo_CGMES");
        assertThat(Part.owner("a//b")).isEqualTo("a__b");
    }

    @Test
    void aLongAuthorityNeedsLittleTime() {
        var text = "x" + "/".repeat(200_000) + "x";
        assertThat(assertTimeoutPreemptively(Duration.ofSeconds(5), () -> Part.owner(text))).hasSize(200_002);
    }
}
