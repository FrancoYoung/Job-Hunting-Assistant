package com.jobassistant.modules.profile.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

/** A invokes these after establishing the authenticated account context. */
public interface ProfileTransferApi {
    enum Strategy { MERGE, REPLACE }
    record MigrationRequest(
        @NotBlank @Size(max = 100) String idempotencyKey,
        @Min(0) long expectedRevision,
        @NotNull Strategy strategy,
        @NotNull @Valid ProfileDocument draft
    ) {}
    record MigrationPreview(ProfileDocument account, ProfileDocument guest, boolean conflict) {}
    MigrationPreview preview(ProfileDocument guest);
    ProfileDocument migrate(MigrationRequest request);
}
