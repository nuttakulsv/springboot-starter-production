package com.example.app.users;

import com.example.app.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * With ADMIN_EMAIL and ADMIN_PASSWORD set, creates that admin on startup. An existing user with that email
 * is promoted only if ADMIN_PASSWORD is their password, so whoever registered the address first cannot
 * become admin. Safe to leave on; unset it once you have an admin.
 */
@Component
class AdminSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminSeeder.class);

    private final AppProperties.Admin admin;
    private final UserRepository repository;
    private final UserService users;
    private final PasswordEncoder passwords;

    AdminSeeder(AppProperties props, UserRepository repository, UserService users, PasswordEncoder passwords) {
        this.admin = props.admin();
        this.repository = repository;
        this.users = users;
        this.passwords = passwords;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (admin.email() == null || admin.password() == null) {
            return;
        }
        repository
                .findByEmail(admin.email())
                .ifPresentOrElse(
                        user -> {
                            if (user.getRole() == Role.ADMIN) {
                                return;
                            }
                            if (!passwords.matches(admin.password(), user.getPasswordHash())) {
                                log.warn(
                                        "{} is registered with a different password, not promoting it to admin",
                                        admin.email());
                                return;
                            }
                            user.setRole(Role.ADMIN);
                            repository.save(user);
                            log.info("{} already existed, role set to admin", admin.email());
                        },
                        () -> {
                            users.create(admin.email(), "Admin", passwords.encode(admin.password()), Role.ADMIN);
                            log.info("Created admin {}", admin.email());
                        });
    }
}
