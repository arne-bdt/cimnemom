package io.github.arnebdt.cimnemom.nmm.config;

import io.github.arnebdt.cimnemom.settings.Range;
import java.nio.file.Path;
import java.util.List;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The settings for moves of objects between models.
 *
 * @param owners        the properties whose target is the owner of an object, without the namespace. A name with the character ^ at its start is a
 *                      property of the owner, and its target belongs to the owner.
 * @param maxObjects    the largest number of objects in one move
 * @param maxStatements the largest number of statements that the service reads for one move
 * @param maxUsers      the largest number of users of one object that the preview contains one by one. For more users, it contains their number and some examples.
 * @param maxCandidates the largest number of objects of the target with one type that the service compares with an object that stays
 * @param maxProposals  the largest number of these objects in an answer
 * @param templatesDirectory the directory with the templates for boundary points, or null for the ones of the program
 */
// [impl->dsn~move-limits~2]
public record MoveLimits(
        @DefaultValue({"Equipment.EquipmentContainer", "^RegulatingCondEq.RegulatingControl", "^TapChanger.TapChangerControl"}) List<String> owners,
        @DefaultValue("10000") int maxObjects,
        @DefaultValue("1000000") int maxStatements,
        @DefaultValue("1000") int maxUsers,
        @DefaultValue("1000") int maxCandidates,
        @DefaultValue("10") int maxProposals,
        Path templatesDirectory) {

    public MoveLimits {
        owners = owners.stream().map(String::strip).filter(name -> !name.isEmpty()).distinct().toList();
        for (var name : owners) {
            if (!name.matches("\\^?[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+")) {
                throw new IllegalArgumentException("The setting nmm.moves.owners must contain names of properties such as Equipment.EquipmentContainer, and not " + name);
            }
        }
        Range.number("nmm.moves.max-objects", maxObjects, 1, 1_000_000);
        Range.number("nmm.moves.max-statements", maxStatements, 1000, 100_000_000);
        Range.number("nmm.moves.max-users", maxUsers, 1, 1_000_000);
        Range.number("nmm.moves.max-candidates", maxCandidates, 1, 1_000_000);
        Range.number("nmm.moves.max-proposals", maxProposals, 1, 1000);
    }
}
