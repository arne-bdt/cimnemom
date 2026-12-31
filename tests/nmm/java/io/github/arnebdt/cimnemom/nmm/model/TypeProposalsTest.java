package io.github.arnebdt.cimnemom.nmm.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.nmm.config.TestSettings;
import io.github.arnebdt.cimnemom.nmm.model.TypeProposals.Proposal;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/** The proposals for the profiles of ENTSO-E, compared with Figure 9 of the NMM Implementation Guide. */
// [utest->dsn~profile-types~4]
class TypeProposalsTest {

    private static final List<String> RESULTS = List.of("TP", "SV");

    /** The proposals with the settings that the program supplies. */
    private static Map<String, Proposal> proposals(String directory) throws IOException {
        var known = TestSettings.supplied().profileTypes().entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey, entry -> ProfileType.of(entry.getValue())));
        return new TypeProposals(known, RESULTS).of(Schemas.read(Path.of("tests/nmm/resources/schemas", directory)));
    }

    private static List<String> names(Map<String, Proposal> all, ProfileType type) {
        return all.entrySet().stream().filter(entry -> entry.getValue().type() == type).map(Map.Entry::getKey).toList();
    }

    @Test
    void theProposalsAgreeWithTheGuide() throws IOException {
        var cgmes = proposals("cgmes-3.0");
        assertThat(names(cgmes, ProfileType.STRUCTURAL)).containsExactly("DL", "EQ", "EQBD", "GL", "OP", "SC");
        assertThat(names(cgmes, ProfileType.MARKET_TIME_UNIT)).containsExactly("SSH", "SV", "TP");
        assertThat(names(cgmes, ProfileType.SCHEDULE)).isEmpty();
        assertThat(names(proposals("cgmes-3.0-dynamics"), ProfileType.STRUCTURAL)).contains("DY");

        var codes = proposals("ncp-2.5.0");
        assertThat(names(codes, ProfileType.STRUCTURAL)).containsExactly("AE", "CO", "DM", "ER", "MA", "OR", "PSP", "RA");
        assertThat(names(codes, ProfileType.SCHEDULE)).containsExactly("AS", "GD", "IAM", "PS", "RAS", "SAR", "SHS", "SIS", "SM");
        assertThat(names(codes, ProfileType.MARKET_TIME_UNIT)).containsExactly("SSI");
    }

    @Test
    void theOldVersionOfTheProfilesHasTheSameTypes() throws IOException {
        var all = proposals("cgmes-2.4.15");
        assertThat(names(all, ProfileType.MARKET_TIME_UNIT)).containsExactly("SSH", "SV", "TP");
        assertThat(names(all, ProfileType.SCHEDULE)).isEmpty();
    }

    @Test
    void eachProposalHasAReason() throws IOException {
        var schemas = Schemas.read(Path.of("tests/nmm/resources/schemas/cgmes-3.0"));
        var all = new TypeProposals(Map.of("GL", ProfileType.SCHEDULE), RESULTS).of(schemas);
        assertThat(all.get("GL")).isEqualTo(new Proposal(ProfileType.SCHEDULE, "The settings of the service contain this type.", false));
        assertThat(all.get("EQBD")).isEqualTo(new Proposal(ProfileType.STRUCTURAL, "It is only for boundaries.", true));
        assertThat(all.get("TP").reason()).isEqualTo("It contains results of a calculation.");
        assertThat(all.get("SSH").reason()).isEqualTo("Most of its objects belong to other profiles.");
        assertThat(all.get("EQ").reason()).isEqualTo("Its schema contains no sign of a time.");
        // Without the setting, the schema of SC gives a different type than the guide.
        assertThat(all.get("SC").type()).isEqualTo(ProfileType.MARKET_TIME_UNIT);
        assertThat(all).doesNotContainKey("FH");
        var own = schemas.with(List.of(SuppliedProfile.all().getFirst().schema(Schemas.USUAL_NAMESPACE)));
        assertThat(new TypeProposals(Map.of(), RESULTS).of(own).values()).filteredOn(Proposal::isFixed).extracting(Proposal::reason)
                .containsExactlyInAnyOrder("It is only for boundaries.", "Its data applies to all times.");
    }

    @Test
    void theGraphKeepsTheTypes() {
        var types = ProfileTypes.of(Map.of("EQ", "structural", "PS", "schedule", "SSH", "market-time-unit"));
        assertThat(ProfileTypes.of(types.graph())).isEqualTo(types);
        assertThat(types.of("TP")).isNull();
        assertThatThrownBy(() -> ProfileTypes.of(Map.of("EQ", "static"))).isInstanceOf(VersionException.class).hasMessageContaining("structural, schedule, market-time-unit");
    }
}
