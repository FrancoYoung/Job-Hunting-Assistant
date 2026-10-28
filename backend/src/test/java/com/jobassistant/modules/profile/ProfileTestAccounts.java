package com.jobassistant.modules.profile;

import com.jobassistant.modules.account.api.*;
import com.jobassistant.modules.account.api.orchestration.AccountWriteGuard;
import java.util.function.Supplier;

/** Unit-test identities only; production uses A's authentication and transaction guard. */
final class ProfileTestAccounts {
    static final AccountWriteGuard WRITABLE = new AccountWriteGuard() {
        public void requireActiveUserForWrite(String userId) { }
        public void requireActiveGuestForWrite(String guestId) { }
    };
    static AccountApi user(Supplier<CurrentUser> current) {
        return new AccountApi() {
            public CurrentUser currentUser() { return current.get(); }
            public CurrentActor currentActor() { var user = current.get(); return user == null ? CurrentActor.anonymous() : CurrentActor.forUser(user); }
            public void requireOwner(String kind, String id) {
                if (!"USER".equals(kind) || current.get() == null || !current.get().userId().equals(id)) throw new SecurityException("Fixture ownership mismatch");
            }
        };
    }
}
