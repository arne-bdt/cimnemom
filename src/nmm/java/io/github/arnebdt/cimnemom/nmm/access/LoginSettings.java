package io.github.arnebdt.cimnemom.nmm.access;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The login with OpenID Connect.
 *
 * @param issuer            the address of the realm in Keycloak for the browsers, or empty for a service without a login
 * @param internalIssuer    the address of the realm for this service, if it is different
 * @param clientId          the name of this service in Keycloak. The access tokens must be for this name.
 * @param clientSecret      the password of this service in Keycloak
 * @param protectedBranches the branches that need the right APPROVE. Branches of scenarios are not protected.
 */
@ConfigurationProperties("nmm.login")
public record LoginSettings(
        @DefaultValue("") String issuer,
        @DefaultValue("") String internalIssuer,
        @DefaultValue("cimnemom") String clientId,
        @DefaultValue("") String clientSecret,
        @DefaultValue("main") List<String> protectedBranches) {

    public LoginSettings {
        issuer = issuer.strip().replaceFirst("/$", "");
        internalIssuer = internalIssuer.isBlank() ? issuer : internalIssuer.strip().replaceFirst("/$", "");
        clientSecret = clientSecret.strip();
        if (!issuer.isEmpty() && clientSecret.isEmpty()) {
            throw new IllegalArgumentException("The setting nmm.login.client-secret is missing.");
        }
    }

    public boolean isEnabled() {
        return !issuer.isEmpty();
    }
}
