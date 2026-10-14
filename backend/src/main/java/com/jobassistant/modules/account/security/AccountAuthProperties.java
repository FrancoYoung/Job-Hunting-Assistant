package com.jobassistant.modules.account.security;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;
import java.time.Duration;

@Validated
@ConfigurationProperties("account.auth")
public class AccountAuthProperties {
    @NotNull private Duration idleTimeout = Duration.ofMinutes(30);
    @NotNull private Duration absoluteTimeout = Duration.ofHours(12);
    @Min(1) private int maxAttemptsPerMinute = 60;
    @Min(1) private int maxAttemptsPerIdentity = 10;
    public Duration getIdleTimeout() { return idleTimeout; }
    public void setIdleTimeout(Duration value) { idleTimeout = positive(value); }
    public Duration getAbsoluteTimeout() { return absoluteTimeout; }
    public void setAbsoluteTimeout(Duration value) { absoluteTimeout = positive(value); }
    public int getMaxAttemptsPerMinute() { return maxAttemptsPerMinute; }
    public void setMaxAttemptsPerMinute(int value) { maxAttemptsPerMinute = value; }
    public int getMaxAttemptsPerIdentity() { return maxAttemptsPerIdentity; }
    public void setMaxAttemptsPerIdentity(int value) { maxAttemptsPerIdentity = value; }
    private static Duration positive(Duration value) {
        if (value == null || value.isZero() || value.isNegative() || value.compareTo(Duration.ofDays(30)) > 0)
            throw new IllegalArgumentException("Account session duration must be positive and at most 30 days");
        return value;
    }
}
