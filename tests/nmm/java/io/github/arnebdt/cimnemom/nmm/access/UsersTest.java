package io.github.arnebdt.cimnemom.nmm.access;

import com.sun.net.httpserver.HttpServer;
import io.github.arnebdt.cimnemom.nmm.access.Grants.Grant;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.web.Access.Operation;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.web.client.RestClient;
import org.springframework.web.method.HandlerMethod;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The service must refuse a request when it does not know the user or the permissions. */
class UsersTest {

    private static final LoginSettings LOGIN = new LoginSettings("https://example.org", "", "cimnemom", "secret", List.of("main"));
    private static final LoginSettings NO_LOGIN = new LoginSettings("", "", "cimnemom", "", List.of("main"));
    private static final Set<Operation> ALL = EnumSet.allOf(Operation.class);
    private static final String GRAPH = "cgmes:model:EQ:example.org_north";

    private static NmmSettings settings(String address) {
        return new Binder(new MapConfigurationPropertySource(Map.of("nmm.store-url", address))).bind("nmm", NmmSettings.class).get();
    }

    private static Users users(LoginSettings login, GrantLog grants, String address) {
        return new Users(login, grants, new StoreClient(settings(address), RestClient.builder()), new DatasetTypes(new DatasetSources.Memory(), new StoreClient(settings(address), RestClient.builder())), new AutomaticMerges.Memory(), new InternalProfiles(settings(address)));
    }

    private static User user(String name, Object roles, String... groups) {
        return User.of(Map.of("sub", "id", "preferred_username", name, "roles", roles, "groups", List.of(groups)));
    }

    private static void login(User user) {
        SecurityContextHolder.getContext().setAuthentication(new User.Token(user, null));
    }

    @AfterEach
    void logout() {
        SecurityContextHolder.clearContext();
    }

    // [utest->dsn~permission-enforcement~1]
    @Test
    void aRequestWithoutAUserIsNotTheLocalUser() {
        var users = users(LOGIN, new GrantLog.Memory(), "http://localhost:1");
        assertThatThrownBy(users::current).isInstanceOfSatisfying(VersionException.class, e -> assertThat(e.code()).isEqualTo(VersionException.Code.FORBIDDEN));
        assertThatThrownBy(() -> users.forReading("grid")).isInstanceOf(VersionException.class);
        assertThatThrownBy(() -> users.canSee("grid")).isInstanceOf(VersionException.class);
        assertThat(users(NO_LOGIN, new GrantLog.Memory(), "http://localhost:1").current().isLocal()).isTrue();
    }

    // [utest->dsn~dataset-permissions~1]
    @Test
    void anErrorOfTheStoreGivesNoPermission() throws Exception {
        var status = new int[] {500};
        var server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            exchange.sendResponseHeaders(status[0], -1);
            exchange.close();
        });
        server.start();
        try {
            var grants = new GrantLog.Memory();
            // The service must ask the store for the source of the dataset, because the entry is only for one dataset.
            grants.add(0, "admin", new Grants(List.of(new Grant("user:anna", "grid", "*", "*", ALL, false)), List.of(), List.of()));
            var users = users(LOGIN, grants, "http://localhost:" + server.getAddress().getPort());
            login(user("anna", List.of("modeler")));
            assertThatThrownBy(() -> users.canSee("study")).isInstanceOf(StoreClient.StoreException.class);
            // Nobody knows the source of a dataset that is not in memory. The next request must ask again.
            for (int each : new int[] {404, 409}) {
                status[0] = each;
                assertThat(users.canSee("study")).isFalse();
                assertThat(users.forReading("study").canRead(GRAPH)).isFalse();
            }
            status[0] = 503;
            assertThatThrownBy(() -> users.forReading("study")).isInstanceOf(StoreClient.StoreException.class);
        } finally {
            server.stop(0);
        }
    }

    // [utest->dsn~login~1]
    @Test
    void theClaimsOfATokenAreNotAlwaysComplete() {
        // The usual token of Keycloak has the roles in this claim.
        var user = User.of(Map.of("sub", "id-1", "preferred_username", " ", "realm_access", Map.of("roles", List.of("modeler", "offline_access"))));
        assertThat(user.name()).isEqualTo("id-1");
        assertThat(user.displayName()).isEqualTo("id-1");
        assertThat(user.rights()).containsExactlyInAnyOrder(Right.READ, Right.EDIT);
        for (var claims : List.<Map<String, Object>>of(Map.of(), Map.of("roles", "model-administrator"), Map.of("realm_access", "model-administrator"),
                Map.of("realm_access", Map.of("roles", "model-administrator")), Map.of("roles", List.of("MODEL-ADMINISTRATOR", 1)))) {
            var guest = User.of(claims);
            assertThat(guest.rights()).as(claims.toString()).isEmpty();
            assertThat(guest.isLocal()).isFalse();
        }
    }

    // [utest->dsn~grants~6]
    @Test
    void anEntryAppliesOnlyToItsSubject() {
        var user = user("anna", List.of("modeler"), "/north");
        for (var own : List.of("user:anna", "role:modeler", "group:/north")) {
            assertThat(access(own, user).canRead(GRAPH)).as(own).isTrue();
        }
        // The names of users, roles and groups can be equal.
        for (var other : List.of("user:Anna", "user:modeler", "user:/north", "role:model-user", "group:anna", "group:/north/a", "group:north")) {
            assertThat(access(other, user).canRead(GRAPH)).as(other).isFalse();
        }
        // An entry gives data, but not the right to use it.
        assertThat(access("user:anna", user("anna", List.of())).canRead(GRAPH)).isFalse();
    }

    private static io.github.arnebdt.cimnemom.web.Access access(String subject, User user) {
        return new Grants(List.of(new Grant(subject, "*", "*", "*", ALL, false)), List.of(), List.of()).access(user, grant -> true, List.of());
    }

    // [utest->dsn~grants~6]
    @Test
    void anIncorrectEntryIsAnError() {
        var read = EnumSet.of(Operation.READ);
        for (var subject : new String[] {null, "", "anna", "user:", "team:a", "role:administrator", "user:" + "x".repeat(296)}) {
            assertInvalid(subject, "*", "*", "*", read);
        }
        for (var profile : new String[] {null, "", "E Q", "EQ:*", "**"}) {
            assertInvalid("user:anna", "*", "*", profile, read);
        }
        assertInvalid("user:anna", " ", "*", "*", read);
        assertInvalid("user:anna", "x".repeat(201), "*", "*", read);
        assertInvalid("user:anna", "*", " ", "*", read);
        // Without the operation READ, a user would change data that he cannot see.
        assertInvalid("user:anna", "*", "*", "*", null);
        assertInvalid("user:anna", "*", "*", "*", EnumSet.of(Operation.UPDATE));
    }

    private static void assertInvalid(String subject, String dataset, String mas, String profile, Set<Operation> operations) {
        assertThatThrownBy(() -> new Grant(subject, dataset, mas, profile, operations, false)).as(subject + " " + dataset + " " + mas + " " + profile + " " + operations)
                .isInstanceOfSatisfying(VersionException.class, e -> assertThat(e.code()).isEqualTo(VersionException.Code.INVALID));
    }

    // [utest->dsn~login~1]
    @Test
    void aServiceWithoutALoginAcceptsNoToken() {
        assertThatThrownBy(() -> new LoginConfiguration(NO_LOGIN, null, null).tokens().decode("eyJ")).isInstanceOf(JwtException.class);
    }

    /** A controller of a developer who forgot the annotation. */
    public static class Forgotten {
        public void get() {
        }
    }

    // [utest->dsn~roles~2]
    @Test
    void aFunctionWithoutARightAnswersNobody() throws Exception {
        var rights = new RightsInterceptor(users(NO_LOGIN, new GrantLog.Memory(), "http://localhost:1"));
        var handler = new HandlerMethod(new Forgotten(), "get");
        assertThatThrownBy(() -> rights.preHandle(new MockHttpServletRequest(), new MockHttpServletResponse(), handler))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("does not tell which right it needs");
    }
}
