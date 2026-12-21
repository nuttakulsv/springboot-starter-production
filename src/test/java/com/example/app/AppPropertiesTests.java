package com.example.app;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.app.config.AppProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class AppPropertiesTests {

    @EnableConfigurationProperties(AppProperties.class)
    static class Config {}

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Config.class)
            .withPropertyValues(
                    "app.jwt.secret=0123456789abcdef0123456789abcdef",
                    "app.jwt.access-token-ttl=15m",
                    "app.jwt.refresh-token-ttl=30d",
                    "app.body-limit=100KB",
                    "app.rate-limit.max=100",
                    "app.rate-limit.auth-max=10",
                    "app.cors-origins= https://a.example.com , ,https://b.example.com");

    @Test
    void bindsTypedValues() {
        runner.run(context -> {
            AppProperties props = context.getBean(AppProperties.class);
            assertThat(props.jwt().accessTokenTtl().toSeconds()).isEqualTo(900);
            assertThat(props.jwt().refreshTokenTtl().toDays()).isEqualTo(30);
            assertThat(props.bodyLimit().toBytes()).isEqualTo(100 * 1024);
            assertThat(props.corsOrigins()).containsExactly("https://a.example.com", "https://b.example.com");
            assertThat(props.admin().email()).isNull();
        });
    }

    @Test
    void reportsEveryProblemAtOnce() {
        runner.withPropertyValues("app.jwt.secret=hunter2-secret", "app.rate-limit.max=0", "app.admin.password=pw-1234")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .rootCause()
                            .message()
                            .contains("set JWT_SECRET to at least 32 characters")
                            .contains("must be greater than or equal to 1")
                            .contains("must be at least 8 characters (ADMIN_PASSWORD)")
                            // a failed start is logged: it must not print the secrets
                            .doesNotContain("hunter2")
                            .doesNotContain("pw-1234");
                });
    }
}
