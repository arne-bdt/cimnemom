package io.github.arnebdt.cimnemom.nmm.access;

import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.web.VersionHeaders;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

/** Examines the rights of the user before each request. */
// [impl->dsn~roles~2]
@Component
class RightsInterceptor implements HandlerInterceptor {

    private final Users users;

    RightsInterceptor(Users users) {
        this.users = users;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (request.getDispatcherType() == DispatcherType.ASYNC) {
            // The end of an answer that this method permitted before.
            return true;
        }
        // Only the framework has functions without this annotation, for example the health. A new package of this service cannot avoid the test.
        if (!(handler instanceof HandlerMethod method) || method.getBeanType().getName().startsWith("org.springframework.")) {
            return true;
        }
        if (request.getHeader(VersionHeaders.OPERATION) != null) {
            // [impl->dsn~named-operations~1]
            throw new VersionException(Code.INVALID, "Only this service itself can send the header " + VersionHeaders.OPERATION + ".");
        }
        var needs = method.getMethodAnnotation(Needs.class);
        if (needs == null) {
            // This is also an error without a login. Then each test finds it.
            throw new IllegalStateException("The method " + method + " does not tell which right it needs.");
        }
        // [impl->dsn~security-events~2]
        var action = !needs.action().isEmpty() ? needs.action() : needs.changes() && needs.value().length > 0 && !Set.of("GET", "HEAD").contains(request.getMethod())
                && Stream.of(needs.value()).noneMatch(right -> right == Right.READ || right == Right.EDIT) ? "configuration-change" : null;
        request.setAttribute(SecurityEvents.ACTION, action);
        var user = users.current();
        if (needs.value().length > 0 && Stream.of(needs.value()).noneMatch(users::has)) {
            throw new VersionException(Code.FORBIDDEN, user.rights().isEmpty()
                    ? "You have no role in cimnemom. An administrator of the login server must give you one."
                    : "You do not have the necessary right. The request needs " + Arrays.stream(needs.value()).map(Enum::name).collect(Collectors.joining(" or ")) + ".");
        }
        // The answer is the same as for a dataset that does not exist.
        // [impl->dsn~dataset-permissions~1]
        if (request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE) instanceof Map<?, ?> variables) {
            for (var name : List.of("dataset", "name")) {
                if (variables.get(name) instanceof String dataset && (name.equals("dataset") || String.valueOf(request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE)).startsWith("/datasets/{name}")) && !users.canSee(dataset)) {
                    // The client cannot see the reason, but the operator can.
                    SecurityEvents.set(request, SecurityEvents.DENIED, "There is no dataset with this name, or the user has no permission for it");
                    throw new VersionException(Code.NOT_FOUND, "There is no dataset " + dataset);
                }
            }
        }
        return true;
    }
}
