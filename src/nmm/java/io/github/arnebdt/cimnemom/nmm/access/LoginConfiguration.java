package io.github.arnebdt.cimnemom.nmm.access;

import io.github.arnebdt.cimnemom.web.VersionHeaders;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.event.InteractiveAuthenticationSuccessEvent;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientProviderBuilder;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.oidc.web.logout.OidcClientInitiatedLogoutSuccessHandler;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.web.HttpSessionOAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2AuthorizationException;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.firewall.HttpFirewall;
import org.springframework.security.web.firewall.StrictHttpFirewall;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import tools.jackson.databind.json.JsonMapper;

/**
 * The login. A browser gets a session, and the tokens stay in this service. A program sends an access token with each request.
 * Keycloak knows the passwords, and also the connections to Google, Microsoft and LDAP.
 */
// [impl->dsn~login~1]
@Configuration
@EnableWebSecurity
class LoginConfiguration implements WebMvcConfigurer {

    private static final String KEYCLOAK = "keycloak";
    private static final String START = "/oauth2/authorization/" + KEYCLOAK;
    /** Get a new access token before the old token ends. */
    private static final int SECONDS_BEFORE_END = 10;

    /** The same rules as in the start page. The last one is possible only in a header. */
    // [impl->dsn~response-headers~1]
    private static final String PAGE_RULES = "default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self'; worker-src 'self'; img-src 'self' data:; "
            + "base-uri 'none'; form-action 'none'; frame-ancestors 'none'";

    private final LoginSettings settings;
    private final RightsInterceptor rights;
    private final CalculationKeys keys;

    LoginConfiguration(LoginSettings settings, RightsInterceptor rights, CalculationKeys keys) {
        this.settings = settings;
        this.keys = keys;
        this.rights = rights;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(rights);
    }

    /** Spring Security sends this event only for the login of a browser, and not for a token in a request. */
    // [impl->dsn~security-events~2]
    @EventListener
    void loggedIn(InteractiveAuthenticationSuccessEvent event) {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            attributes.getRequest().setAttribute(SecurityEvents.USER, SecurityEvents.nameOf(event.getAuthentication()));
            SecurityEvents.set(attributes.getRequest(), "login", null);
        }
    }

    /** The names of branches can contain these characters. */
    @Bean
    HttpFirewall firewall() {
        var firewall = new StrictHttpFirewall();
        firewall.setAllowUrlEncodedPercent(true);
        firewall.setAllowSemicolon(true);
        return firewall;
    }

    @Bean
    SecurityFilterChain security(HttpSecurity http, @Qualifier("tokens") JwtDecoder tokens) throws Exception {
        // The access filter rejects the requests of other web pages. It also applies to the logout.
        http.csrf(AbstractHttpConfigurer::disable);
        // Together with the default headers: no frames, no guess of the content type, and no copy in the cache of the browser.
        // [impl->dsn~response-headers~1]
        http.headers(headers -> headers.contentSecurityPolicy(policy -> policy.policyDirectives(PAGE_RULES)).referrerPolicy(policy -> policy.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER)));
        http.addFilterBefore(keys.filter(), AuthorizationFilter.class);
        if (!settings.isEnabled()) {
            return http.authorizeHttpRequests(all -> all.anyRequest().permitAll())
                    .logout(AbstractHttpConfigurer::disable).requestCache(AbstractHttpConfigurer::disable)
                    .sessionManagement(all -> all.sessionCreationPolicy(SessionCreationPolicy.STATELESS)).build();
        }
        var registrations = new InMemoryClientRegistrationRepository(registration());
        var clients = new HttpSessionOAuth2AuthorizedClientRepository();
        var logout = new OidcClientInitiatedLogoutSuccessHandler(registrations);
        logout.setPostLogoutRedirectUri("{baseUrl}/");
        // The rules of the page do not permit a form. Thus a script sends the request and then opens this address.
        logout.setRedirectStrategy((request, response, address) -> {
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.getOutputStream().write(JsonMapper.shared().writeValueAsBytes(Map.of("location", address)));
        });
        // After the login, the browser opens the page that the user wanted.
        var requests = new HttpSessionRequestCache();
        requests.setRequestMatcher(request -> HttpMethod.GET.matches(request.getMethod()) && request.getRequestURI().equals("/"));
        var manager = new DefaultOAuth2AuthorizedClientManager(registrations, clients);
        manager.setAuthorizedClientProvider(OAuth2AuthorizedClientProviderBuilder.builder().refreshToken().build());
        return http
                .authorizeHttpRequests(all -> all.dispatcherTypeMatchers(DispatcherType.ERROR, DispatcherType.ASYNC).permitAll()
                        .requestMatchers("/actuator/health/**", "/actuator/health", "/actuator/prometheus").permitAll().anyRequest().authenticated())
                .requestCache(cache -> cache.requestCache(requests))
                .oauth2Login(login -> login.loginPage(START).clientRegistrationRepository(registrations).authorizedClientRepository(clients)
                        .failureHandler((request, response, e) -> {
                            SecurityEvents.set(request, "login", e.getMessage());
                            problem(response, HttpServletResponse.SC_FORBIDDEN, "login", "The login failed. Open the start page to try again.");
                        }))
                .oauth2ResourceServer(server -> server.authenticationEntryPoint(entryPoint())
                        .jwt(jwt -> jwt.decoder(tokens).jwtAuthenticationConverter(token -> new User.Token(User.of(token.getClaims()), token.getExpiresAt()))))
                .logout(all -> all.logoutRequestMatcher(request -> HttpMethod.POST.matches(request.getMethod()) && request.getRequestURI().equals("/logout")).logoutSuccessHandler((request, response, authentication) -> {
                    if (authentication != null) {
                        request.setAttribute(SecurityEvents.USER, SecurityEvents.nameOf(authentication));
                        SecurityEvents.set(request, "logout", null);
                    }
                    logout.onLogoutSuccess(request, response, authentication);
                }))
                .exceptionHandling(all -> all.authenticationEntryPoint(entryPoint()))
                .addFilterBefore(new SessionUser(clients, manager, tokens), AuthorizationFilter.class)
                .addFilterAfter(new Author(), AuthorizationFilter.class)
                .build();
    }

    private ClientRegistration registration() {
        var connect = "/protocol/openid-connect";
        return ClientRegistration.withRegistrationId(KEYCLOAK).clientId(settings.clientId()).clientSecret(settings.clientSecret())
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC).authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .clientSettings(ClientRegistration.ClientSettings.builder().requireProofKey(true).build())
                .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}").scope("openid", "profile").userNameAttributeName("sub")
                .issuerUri(settings.issuer()).authorizationUri(settings.issuer() + connect + "/auth")
                .tokenUri(settings.internalIssuer() + connect + "/token").jwkSetUri(settings.internalIssuer() + connect + "/certs")
                .providerConfigurationMetadata(Map.of("end_session_endpoint", settings.issuer() + connect + "/logout")).build();
    }

    /** Reads access tokens. A token for a different service of the same Keycloak is not valid here. */
    @Bean("tokens")
    JwtDecoder tokens() {
        if (!settings.isEnabled()) {
            return token -> {
                throw new JwtException("The service has no login.");
            };
        }
        var decoder = NimbusJwtDecoder.withJwkSetUri(settings.internalIssuer() + "/protocol/openid-connect/certs").build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer(settings.issuer()),
                new JwtClaimValidator<List<String>>(JwtClaimNames.AUD, names -> names != null && names.contains(settings.clientId()))));
        return decoder;
    }

    /** A page goes to the login. A program and the web interface get an error, because they cannot follow the address. */
    private static AuthenticationEntryPoint entryPoint() {
        return (request, response, e) -> {
            if (HttpMethod.GET.matches(request.getMethod()) && request.getHeader(HttpHeaders.AUTHORIZATION) == null
                    && ("document".equals(request.getHeader("Sec-Fetch-Dest"))
                    || String.valueOf(request.getHeader(HttpHeaders.ACCEPT)).contains(MediaType.TEXT_HTML_VALUE))) {
                response.sendRedirect(START);
                return;
            }
            if (e != null) {
                request.setAttribute(SecurityEvents.REASON, e.getMessage());
            }
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
            problem(response, HttpServletResponse.SC_UNAUTHORIZED, "login", "Send a valid access token, or open the start page to log in.");
        };
    }

    /** @param detail a text without quotation marks */
    static void problem(HttpServletResponse response, int status, String code, String detail) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.getOutputStream().write(("{\"status\":" + status + ",\"code\":\"" + code + "\",\"detail\":\"" + detail + "\"}").getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Finds the user of a session. The roles come from the access token, which is valid only for some minutes. Thus a change in
     * Keycloak has an effect after this time, also in an open session.
     */
    // [impl->dsn~login-session~2]
    private static final class SessionUser extends OncePerRequestFilter {
        private final HttpSessionOAuth2AuthorizedClientRepository clients;
        private final DefaultOAuth2AuthorizedClientManager manager;
        private final JwtDecoder tokens;

        SessionUser(HttpSessionOAuth2AuthorizedClientRepository clients, DefaultOAuth2AuthorizedClientManager manager, JwtDecoder tokens) {
            this.clients = clients;
            this.manager = manager;
            this.tokens = tokens;
        }

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
            if (SecurityContextHolder.getContext().getAuthentication() instanceof OAuth2AuthenticationToken login) {
                try {
                    var token = tokens.decode(client(login, request, response).getAccessToken().getTokenValue());
                    // The session keeps the login. This context is only for the request.
                    SecurityContextHolder.setContext(new SecurityContextImpl(new User.Token(User.of(token.getClaims()), null)));
                } catch (OAuth2AuthorizationException | JwtException e) {
                    SecurityEvents.set(request, "session-end", e.getMessage());
                    SecurityContextHolder.clearContext();
                    var session = request.getSession(false);
                    if (session != null) {
                        session.invalidate();
                    }
                    entryPoint().commence(request, response, null);
                    return;
                }
            }
            chain.doFilter(request, response);
        }

        private OAuth2AuthorizedClient client(OAuth2AuthenticationToken login, HttpServletRequest request, HttpServletResponse response) {
            var session = request.getSession();
            OAuth2AuthorizedClient client = clients.loadAuthorizedClient(KEYCLOAK, login, request);
            if (client != null && !isOld(client)) {
                return client;
            }
            // The web interface sends many requests at the same time. Only one of them gets the new token.
            synchronized (session.getId().intern()) {
                client = clients.loadAuthorizedClient(KEYCLOAK, login, request);
                if (client != null && isOld(client)) {
                    client = manager.authorize(OAuth2AuthorizeRequest.withAuthorizedClient(client).principal(login)
                            .attribute(HttpServletRequest.class.getName(), request).attribute(HttpServletResponse.class.getName(), response).build());
                }
            }
            if (client == null) {
                throw new JwtException("The session has no access token.");
            }
            return client;
        }

        private static boolean isOld(OAuth2AuthorizedClient client) {
            var end = client.getAccessToken().getExpiresAt();
            return end == null || end.isBefore(Instant.now().plusSeconds(SECONDS_BEFORE_END));
        }
    }

    /** The author of a commit is always the user of the login. */
    // [impl->dsn~login-author~1]
    private static final class Author extends OncePerRequestFilter {

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
            var authentication = SecurityContextHolder.getContext().getAuthentication();
            if (authentication == null || !(authentication.getPrincipal() instanceof User user)) {
                chain.doFilter(request, response);
                return;
            }
            var author = VersionHeaders.encode(user.name());
            request.setAttribute(SecurityEvents.USER, user.nameWithWorkflow(user.name()));
            chain.doFilter(new HttpServletRequestWrapper(request) {
                @Override
                public String getHeader(String name) {
                    return VersionHeaders.AUTHOR.equalsIgnoreCase(name) ? author : super.getHeader(name);
                }

                @Override
                public Enumeration<String> getHeaders(String name) {
                    return VersionHeaders.AUTHOR.equalsIgnoreCase(name) ? Collections.enumeration(List.of(author)) : super.getHeaders(name);
                }
            }, response);
        }
    }
}
