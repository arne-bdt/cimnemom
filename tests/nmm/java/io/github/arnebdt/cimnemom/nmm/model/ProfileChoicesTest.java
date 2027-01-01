package io.github.arnebdt.cimnemom.nmm.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.nmm.model.ProfileChoices.Choice;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.nio.file.Path;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.jena.graph.NodeFactory;
import org.junit.jupiter.api.Test;

// [utest->dsn~profile-choices~1]
class ProfileChoicesTest {

    @Test
    void theGraphKeepsTheChoices() {
        var choices = new ProfileChoices(ProfileChoices.zone("Europe/Brussels"), Map.of("EQ", new Choice(true, AppliesTo.WHOLE_STUDY), "SSH", new Choice(false, AppliesTo.HOURLY), "TP", new Choice(null, AppliesTo.EXACT)));
        assertThat(ProfileChoices.of(choices.graph())).isEqualTo(choices);
        assertThat(ProfileChoices.NONE.graph().isEmpty()).isTrue();
        assertThat(choices.inMasterData("TP")).isNull();
        assertThat(choices.inMasterData("OTHER")).isNull();
        assertThat(choices.appliesTo("OTHER")).isNull();
    }

    @Test
    void aWrongValueIsNoDecision() {
        var graph = new ProfileChoices(ZoneOffset.UTC, Map.of("SSH", new Choice(true, AppliesTo.HOURLY))).graph();
        graph.add(NodeFactory.createURI(Schemas.START + "EQ"), WorkingData.property("appliesTo"), NodeFactory.createLiteralString("weekly"));
        graph.add(ProfileChoices.GRAPH, WorkingData.property("timeZone"), NodeFactory.createLiteralString("Mars"));
        assertThat(ProfileChoices.of(graph).profiles().keySet()).containsExactly("SSH");
        assertThat(ProfileChoices.of(graph).zone()).isEqualTo(ZoneOffset.UTC);
        assertThatThrownBy(() -> AppliesTo.of("weekly")).isInstanceOf(VersionException.class).hasMessageContaining("whole-study, daily, hourly, quarter-hourly, exact");
        assertThatThrownBy(() -> ProfileChoices.zone("Mars")).isInstanceOf(VersionException.class);
    }

    /** The service never decides. Only the setting of the operator and the schema itself give a value. */
    @Test
    void aNewProfileHasNoDecision() throws Exception {
        var schemas = Schemas.read(Path.of("tests/nmm/resources/schemas/cgmes-3.0"));
        assertThat(ProfileChoices.NONE.with(schemas, Map.of()).profiles()).isEmpty();
        var usual = ProfileChoices.usual("x", Map.of("eq", "in-master-data,whole-study", "OTHER", "only-in-studies, hourly"));
        var choices = ProfileChoices.NONE.with(schemas, usual);
        assertThat(choices.profiles()).isEqualTo(Map.of("EQ", new Choice(true, AppliesTo.WHOLE_STUDY)));
        // A decision stays.
        var own = new ProfileChoices(ZoneOffset.UTC, Map.of("EQ", new Choice(false, AppliesTo.DAILY)));
        assertThat(own.with(schemas, usual)).isEqualTo(own);
        var independent = ProfileChoices.NONE.with(Schemas.read(Path.of("tests/nmm/resources/schemas/ncp-2.5.0")), Map.of());
        assertThat(independent.profiles()).isEmpty();
    }

    @Test
    void theSettingHasACheck() {
        for (var wrong : List.of("", "in-master-data", "structural", "in-master-data,weekly", "maybe,hourly", "only-in-studies,hourly,daily")) {
            assertThatThrownBy(() -> ProfileChoices.usual("nmm.profile-choices", Map.of("SM", wrong))).as(wrong).isInstanceOf(IllegalArgumentException.class)
                    .hasMessageStartingWith("The setting nmm.profile-choices.SM has the value \"" + wrong + "\".");
        }
    }

    /** The names of the graphs do not contain the end of the profile for boundaries. */
    // [utest->dsn~master-data-rule~3]
    @Test
    void aBoundaryUsesItsOwnProfileIfThereIsOne() {
        assertThat(ProfileChoices.deciding(Part.Kind.BOUNDARY, "EQ", Set.of("EQ", "EQBD")::contains)).isEqualTo("EQBD");
        assertThat(ProfileChoices.deciding(Part.Kind.BOUNDARY, "EQ", Set.of("EQ")::contains)).isEqualTo("EQ");
        assertThat(ProfileChoices.deciding(Part.Kind.GRID, "EQ", Set.of("EQ", "EQBD")::contains)).isEqualTo("EQ");
    }
}
