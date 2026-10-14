package com.jobassistant.modules.account.api.orchestration;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** A signed, expiring execution grant. No HTTP request accepts this type or exposes its signature. */
public final class DeletionTaskContext {
    private final String deletionId, targetUserId, module, claimToken, signature;
    private final DeletionPhase phase;
    private final long leaseVersion;
    private final Instant expiresAt;
    private DeletionTaskContext(String deletionId, String targetUserId, String module, DeletionPhase phase,
        String claimToken, long leaseVersion, Instant expiresAt, String signature) {
        this.deletionId = deletionId; this.targetUserId = targetUserId; this.module = module; this.phase = phase;
        this.claimToken = claimToken; this.leaseVersion = leaseVersion; this.expiresAt = expiresAt; this.signature = signature;
    }
    public String deletionId() { return deletionId; }
    public String targetUserId() { return targetUserId; }
    public String module() { return module; }
    public DeletionPhase phase() { return phase; }
    public String claimToken() { return claimToken; }
    public long leaseVersion() { return leaseVersion; }
    public Instant expiresAt() { return expiresAt; }
    @Override public String toString() { return "DeletionTaskContext[redacted execution grant]"; }

    /** Each A process keeps one issuer. A new issuer cannot forge grants accepted by that process. */
    public static final class Issuer {
        private final byte[] key = new byte[32];
        public Issuer() { new SecureRandom().nextBytes(key); }
        public DeletionTaskContext issue(String deletionId, String targetUserId, String module, DeletionPhase phase,
            String token, long version, Instant expiry) {
            var unsigned = new DeletionTaskContext(deletionId, targetUserId, module, phase, token, version, expiry, "");
            return new DeletionTaskContext(deletionId, targetUserId, module, phase, token, version, expiry,
                Base64.getUrlEncoder().withoutPadding().encodeToString(sign(unsigned)));
        }
        public boolean verifies(DeletionTaskContext context) {
            if (context == null) return false;
            try { return MessageDigest.isEqual(sign(context), Base64.getUrlDecoder().decode(context.signature)); }
            catch (IllegalArgumentException invalid) { return false; }
        }
        private byte[] sign(DeletionTaskContext context) {
            try {
                Mac mac = Mac.getInstance("HmacSHA256"); mac.init(new SecretKeySpec(key, "HmacSHA256"));
                for (String field : new String[] {context.deletionId, context.targetUserId, context.module,
                    context.phase.name(), context.claimToken, Long.toString(context.leaseVersion),
                    Long.toString(context.expiresAt.toEpochMilli())}) {
                    byte[] bytes = field.getBytes(StandardCharsets.UTF_8);
                    mac.update(Integer.toString(bytes.length).getBytes(StandardCharsets.US_ASCII)); mac.update((byte) ':'); mac.update(bytes);
                }
                return mac.doFinal();
            } catch (java.security.GeneralSecurityException unavailable) { throw new IllegalStateException("Deletion signature unavailable"); }
        }
    }
}
