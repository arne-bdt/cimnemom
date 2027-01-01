package io.github.arnebdt.cimnemom.core.server;

import io.github.arnebdt.cimnemom.core.api.GridRef;
import io.github.arnebdt.cimnemom.core.grid.CallerGrids;
import io.github.arnebdt.cimnemom.core.grid.GridSystem;
import io.github.arnebdt.cimnemom.core.grid.Problem;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.MethodParameter;
import org.springframework.core.convert.converter.Converter;
import org.springframework.format.FormatterRegistry;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.util.WebUtils;

/** What applies to each request: a person, and only known parameters. An address gets its data only from the parameter {@link CallerGrids}. */
@Configuration
class Requests implements WebMvcConfigurer, HandlerInterceptor, HandlerMethodArgumentResolver {

    static final String COOKIE = "user";
    private final GridSystem system;
    private final List<String> people;

    Requests(GridSystem system, Options options) {
        this.system = system;
        this.people = options.login().test();
    }

    /** The name of the person, or null before the login. */
    String who(HttpServletRequest request) {
        var cookie = WebUtils.getCookie(request, COOKIE);
        return cookie != null && people.contains(cookie.getValue()) ? cookie.getValue() : null;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (handler instanceof HandlerMethod method) {
            if (method.getBeanType() != LoginController.class && who(request) == null) {
                throw new Problem("not-logged-in", Map.of());
            }
            if (Stream.of(method.getMethodParameters()).anyMatch(parameter -> parameter.getParameterType() == Map.class)) {
                return true; // The component examines its own parameters.
            }
            var known = Stream.of(method.getMethodParameters()).filter(parameter -> parameter.hasParameterAnnotation(RequestParam.class)).map(parameter -> parameter.getParameter().getName()).collect(Collectors.toSet());
            request.getParameterMap().keySet().stream().filter(name -> !known.contains(name)).findFirst().ifPresent(name -> {
                throw new Problem("unknown-parameter", Map.of("name", name));
            });
        }
        return true;
    }

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return parameter.getParameterType() == CallerGrids.class;
    }

    @Override
    public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer container, NativeWebRequest request, WebDataBinderFactory factory) {
        return system.grids(who(request.getNativeRequest(HttpServletRequest.class)));
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this);
    }

    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(this);
    }

    @Override
    public void addFormatters(FormatterRegistry registry) {
        registry.addConverter(String.class, GridRef.class, (Converter<String, GridRef>) GridRef::new);
    }
}
