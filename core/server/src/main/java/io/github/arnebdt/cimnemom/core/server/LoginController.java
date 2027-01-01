package io.github.arnebdt.cimnemom.core.server;

import io.github.arnebdt.cimnemom.core.grid.Problem;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** A login without a password, only for tests. The setting login.test contains the people, and without this setting nobody can log in. */
@RestController
class LoginController {

    /** @param test all people who can log in */
    record Me(String name, List<String> test) {
    }

    record Login(String name) {
    }

    private final Requests requests;
    private final List<String> people;

    LoginController(Requests requests, Options options) {
        this.requests = requests;
        this.people = options.login().test();
    }

    @GetMapping("/api/me")
    Me me(HttpServletRequest request) {
        return new Me(requests.who(request), people);
    }

    @PostMapping("/api/login")
    ResponseEntity<Me> login(@RequestBody Login login) {
        if (!people.contains(login.name())) {
            throw new Problem("unknown-person", Map.of());
        }
        // No other site can use the cookie.
        var cookie = ResponseCookie.from(Requests.COOKIE, login.name()).path("/").httpOnly(true).sameSite("Strict").build();
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, cookie.toString()).body(new Me(login.name(), people));
    }
}
