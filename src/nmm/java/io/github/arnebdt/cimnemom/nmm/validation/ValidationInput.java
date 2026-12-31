package io.github.arnebdt.cimnemom.nmm.validation;

import io.github.arnebdt.cimnemom.nmm.context.Context;
import io.github.arnebdt.cimnemom.nmm.model.RuleSets.RuleSet;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/**
 * A hash of all facts that can change the results of a validation. Two validations with the same hash give the same results, also if they
 * examine different commits.
 */
// [impl->dsn~quality-gates~3]
final class ValidationInput {

    /** A different number makes all stored hashes invalid. Change it if the service calculates the results in a different way. */
    private static final String FORM = "1";

    private ValidationInput() {
    }

    /**
     * @param mas      the authorities of the validation
     * @param version  the version of the schemas, the shapes and the descriptions of the profiles
     * @param solution the profile with the result of a power flow
     */
    static String of(List<String> mas, Context context, String version, RuleSet rules, String solution) {
        var facts = new ArrayList<String>();
        facts.addAll(List.of(FORM, version, solution, String.valueOf(context.scenarioTime()), String.valueOf(rules.profiles())));
        // The start of each list makes the end of the list before it clear.
        facts.add("mas");
        mas.stream().sorted().forEach(facts::add);
        facts.add("data");
        context.chosen().stream().map(item -> item.data().part().model() + " " + item.data().revision() + " " + (item.model() == null ? "" : item.model().model() + "\n" + item.model().header()))
                .sorted().forEach(facts::add);
        facts.add("shapes");
        facts.addAll(rules.shapes());
        facts.add("off");
        facts.addAll(rules.off());
        return hash(facts);
    }

    static String hash(List<String> facts) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            for (var fact : facts) {
                digest.update(fact.getBytes(StandardCharsets.UTF_8));
                digest.update((byte) 0);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
