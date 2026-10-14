package com.jobassistant.modules.account.security;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

@Component
@Validated
@ConfigurationProperties("account.guest")
public class AccountGuestProperties {
    @NotNull private Duration lifetime = Duration.ofDays(7);
    @Min(1) private int maxCreationsPerHour = 20;

    public Duration getLifetime() { return lifetime; }
    public void setLifetime(Duration value) {
        if (value == null || value.compareTo(Duration.ofSeconds(1)) < 0 || value.compareTo(Duration.ofDays(30)) > 0)
            throw new IllegalArgumentException("Guest lifetime must be between one second and thirty days");
        lifetime = value;
    }
    public int getMaxCreationsPerHour() { return maxCreationsPerHour; }
    public void setMaxCreationsPerHour(int value) { maxCreationsPerHour = value; }
}
