package com.jobassistant.modules.account.deletion;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import java.time.Duration;

@Component
public class DeletionProperties {
    public final boolean workerEnabled;
    public final Duration lease, callTimeout, backoff;
    public final int automaticAttempts;
    public DeletionProperties(@Value("${account.deletion.worker-enabled:true}") boolean workerEnabled,
        @Value("${account.deletion.lease:PT2M}") Duration lease,
        @Value("${account.deletion.call-timeout:PT15S}") Duration callTimeout,
        @Value("${account.deletion.retry-backoff:PT5S}") Duration backoff,
        @Value("${account.deletion.max-automatic-attempts:5}") int attempts) {
        if (lease.isNegative() || lease.isZero() || lease.compareTo(Duration.ofHours(1)) > 0
            || callTimeout.isNegative() || callTimeout.isZero() || callTimeout.compareTo(lease) >= 0
            || backoff.isNegative() || backoff.isZero() || attempts < 1 || attempts > 20) {
            throw new IllegalArgumentException("Invalid account deletion timing configuration");
        }
        this.workerEnabled = workerEnabled; this.lease = lease; this.callTimeout = callTimeout;
        this.backoff = backoff; this.automaticAttempts = attempts;
    }
}
