package com.jobassistant.modules.profile;

import com.jobassistant.modules.account.api.CurrentUser;
import com.jobassistant.modules.profile.api.PdfOriginal;
import com.jobassistant.modules.profile.api.ProfileOwner;
import com.jobassistant.modules.profile.repository.PdfOriginalRepository;
import com.jobassistant.modules.profile.service.*;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

class PdfOriginalServiceTest {
    @Test void deletingOriginalKeepsConfirmedFactsAndHistoricalBasis() {
        try (var validator = Validation.buildDefaultValidatorFactory()) {
            var repository = new ProfileServiceTest.MemoryRepository();
            var profiles = new ProfileService(ProfileTestAccounts.user(() -> new CurrentUser("account-a", "test", "USER")), repository, validator.getValidator(), ProfileTestAccounts.WRITABLE);
            profiles.save(ProfileServiceTest.complete(), 0);
            var snapshot = profiles.getConfirmedSnapshot("account-a");
            var originals = new PdfOriginalService(profiles, new MemoryOriginals());
            var file = originals.store("../../fictional.pdf", new byte[] {1, 2, 3}, 1);
            assertThat(file.fileName()).isEqualTo("fictional.pdf");
            originals.delete(file.importId());
            assertThat(originals.list()).isEmpty();
            assertThat(profiles.getConfirmedSnapshot("account-a")).isEqualTo(snapshot);
            assertThat(profiles.getSnapshotAt("account-a", 1)).isEqualTo(snapshot);
        }
    }
    @Test void otherAccountsCannotDownloadOrDeleteOriginals() {
        try (var validator = Validation.buildDefaultValidatorFactory()) {
            String[] owner = {"account-a"};
            var profiles = new ProfileService(ProfileTestAccounts.user(() -> new CurrentUser(owner[0], "test", "USER")), new ProfileServiceTest.MemoryRepository(), validator.getValidator(), ProfileTestAccounts.WRITABLE);
            var originals = new PdfOriginalService(profiles, new MemoryOriginals());
            var file = originals.store("fictional.pdf", new byte[] {1, 2, 3}, 1);
            owner[0] = "account-b";
            assertThat(originals.list()).isEmpty();
            assertThatThrownBy(() -> originals.read(file.importId())).hasMessageContaining("无权访问");
            assertThatThrownBy(() -> originals.delete(file.importId())).hasMessageContaining("无权访问");
            owner[0] = "account-a";
            assertThat(originals.read(file.importId())).containsExactly(1, 2, 3);
        }
    }
    static class MemoryOriginals implements PdfOriginalRepository {
        record Key(ProfileOwner owner, String fileId) { }
        final Map<Key, PdfOriginal> metadata = new HashMap<>();
        final Map<Key, byte[]> bytes = new HashMap<>();
        public void store(ProfileOwner owner, PdfOriginal original, byte[] content) { var key = new Key(owner, original.importId()); metadata.put(key, original); bytes.put(key, content.clone()); }
        public List<PdfOriginal> list(ProfileOwner owner) { return metadata.entrySet().stream().filter(e -> e.getKey().owner().equals(owner)).map(Map.Entry::getValue).toList(); }
        public Optional<byte[]> read(ProfileOwner owner, String id) { return Optional.ofNullable(bytes.get(new Key(owner, id))).map(byte[]::clone); }
        public boolean delete(ProfileOwner owner, String id) { var key = new Key(owner, id); bytes.remove(key); return metadata.remove(key) != null; }
        public void deleteAll(ProfileOwner owner) { new ArrayList<>(list(owner)).forEach(o -> delete(owner, o.importId())); }
        public void moveGuestOriginals(String guestId, String userId) {
            var source = ProfileOwner.guest(guestId); var target = ProfileOwner.user(userId);
            for (var original : list(source)) store(target, original, read(source, original.importId()).orElseThrow());
            deleteAll(source);
        }
    }
}
