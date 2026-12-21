package com.example.app.users;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.app.E2ETest;
import com.example.app.config.AppProperties;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;

class UsersTests extends E2ETest {

    @Autowired
    UserRepository repository;

    @Autowired
    UserService users;

    @Autowired
    PasswordEncoder passwords;

    @Test
    void adminSeedingPromotesAnExistingAccountOnlyWithItsPassword() {
        Credentials credentials = registerUser().credentials();
        seedAdmin(credentials.email(), "someone-elses-password");
        assertThat(repository.findByEmail(credentials.email()).orElseThrow().getRole())
                .isEqualTo(Role.USER);

        seedAdmin(credentials.email(), credentials.password());
        assertThat(repository.findByEmail(credentials.email()).orElseThrow().getRole())
                .isEqualTo(Role.ADMIN);
    }

    private void seedAdmin(String email, String password) {
        AppProperties props = new AppProperties(null, null, null, null, new AppProperties.Admin(email, password));
        new AdminSeeder(props, repository, users, passwords).run(null);
    }

    private String adminToken() {
        Credentials credentials = registerUser().credentials();
        User user = repository.findByEmail(credentials.email()).orElseThrow();
        user.setRole(Role.ADMIN);
        repository.save(user);
        return bearer(login(credentials));
    }

    @Test
    void updatesTheCurrentUser() {
        String token = bearer(registerUser().tokens());
        http.patch()
                .uri("/v1/users/me")
                .header("Authorization", token)
                .body(Map.of("name", "  สมชาย ใจดี  "))
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody()
                .jsonPath("$.name")
                .isEqualTo("สมชาย ใจดี");
    }

    @Test
    void rejectsAnEmptyName() {
        String token = bearer(registerUser().tokens());
        http.patch()
                .uri("/v1/users/me")
                .header("Authorization", token)
                .body(Map.of("name", "   "))
                .exchange()
                .expectStatus()
                .isBadRequest()
                .expectBody()
                .jsonPath("$.errors.length()")
                .isEqualTo(1)
                .jsonPath("$.errors[0].path")
                .isEqualTo("name");
    }

    @Test
    void keepsTheUserListAdminOnly() {
        String token = bearer(registerUser().tokens());
        http.get()
                .uri("/v1/users")
                .header("Authorization", token)
                .exchange()
                .expectStatus()
                .isForbidden()
                .expectBody()
                .jsonPath("$.errorCode")
                .isEqualTo("AUTH_FORBIDDEN");
    }

    @Test
    void paginatesTheUserListForAdmins() {
        String token = adminToken();
        registerUser();
        registerUser();
        registerUser();

        http.get()
                .uri("/v1/users?page=2&limit=2")
                .header("Authorization", token)
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody()
                .jsonPath("$.meta.page")
                .isEqualTo(2)
                .jsonPath("$.meta.limit")
                .isEqualTo(2)
                .jsonPath("$.data.length()")
                .isEqualTo(2)
                .jsonPath("$.data[0].passwordHash")
                .doesNotExist();
    }

    @Test
    void validatesQueryParameters() {
        String token = adminToken();
        http.get()
                .uri("/v1/users?limit=500")
                .header("Authorization", token)
                .exchange()
                .expectStatus()
                .isBadRequest()
                .expectBody()
                .jsonPath("$.errors[0].path")
                .isEqualTo("limit");
        http.get()
                .uri("/v1/users?page=abc")
                .header("Authorization", token)
                .exchange()
                .expectStatus()
                .isBadRequest()
                .expectBody()
                .jsonPath("$.errors[0].path")
                .isEqualTo("page");
    }
}
