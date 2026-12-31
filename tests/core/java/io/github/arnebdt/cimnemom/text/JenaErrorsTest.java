package io.github.arnebdt.cimnemom.text;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import org.apache.jena.graph.Node;
import org.apache.jena.rdfpatch.PatchException;
import org.apache.jena.rdfpatch.RDFPatchOps;
import org.apache.jena.sparql.core.DatasetGraphFactory;
import org.junit.jupiter.api.Test;

/**
 * Shows that Jena still has the errors for which this module has a workaround. If a test fails after an update of Jena, Jena corrected the error, and
 * somebody can remove the workaround. The table in docs/jena-workarounds.md tells how.
 */
class JenaErrorsTest {

    private static Node subject(String patch) {
        var data = DatasetGraphFactory.create();
        RDFPatchOps.applyChange(data, RDFPatchOps.read(new ByteArrayInputStream(patch.getBytes(StandardCharsets.UTF_8))));
        return data.getDefaultGraph().find().next().getSubject();
    }

    @Test
    void theReaderOfAPatchStillDoesNotCompleteAShortName() {
        String subject = null;
        try {
            subject = subject("PA \"a\" <http://example.org/> .\nA a:line1 a:p a:o .\n").toString();
        } catch (PatchException e) {
            fail("Jena now rejects a short name. PatchTexts must stay, because it completes the names. Change the row \"patch-prefixes\" in docs/jena-workarounds.md, and this test", e);
        }
        assertThat(subject).as(isCorrected("patch-prefixes")).isNotEqualTo("http://example.org/line1");
    }

    @Test
    void theReaderOfAPatchStillCutsTheLabelOfABlankNode() {
        assertThat(subject("A _:abc <http://example.org/p> <http://example.org/o> .\n").getBlankNodeLabel()).as(isCorrected("patch-labels")).isEqualTo("bc");
    }

    private static String isCorrected(String workaround) {
        return "Jena corrected the error. Remove the workaround \"" + workaround + "\", as docs/jena-workarounds.md describes it";
    }
}
