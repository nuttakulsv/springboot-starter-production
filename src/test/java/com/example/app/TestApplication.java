package com.example.app;

import org.springframework.boot.SpringApplication;

/**
 * Local development entry point: {@code ./mvnw spring-boot:test-run}. Runs the real application on an
 * embedded PostgreSQL whose data lives in ./.data/postgres. Set DATABASE_URL and JWT_SECRET and use
 * {@code ./mvnw spring-boot:run} to work against your own server instead.
 */
public class TestApplication {

    public static void main(String[] args) {
        System.setProperty("dev.postgres.data-dir", ".data/postgres");
        SpringApplication.from(Application::main).with(LocalPostgres.class).run(args);
    }
}
