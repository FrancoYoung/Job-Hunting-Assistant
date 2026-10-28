package com.jobassistant.modules.profile.api;

/** B's trusted migration core calls this inside its owner-checked transaction; never exposed as an HTTP operation. */
public interface ProfileOriginalTransfer {
    void moveGuestOriginals(String guestId, String userId);
}
