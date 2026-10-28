package com.jobassistant.modules.profile.repository;

import com.jobassistant.modules.profile.api.PdfOriginal;
import com.jobassistant.modules.profile.api.ProfileOwner;
import com.jobassistant.shared.error.ModuleNotReadyException;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;
import java.util.List;
import java.util.Optional;

@Repository
@Profile("!mysql")
public class UnavailablePdfOriginalRepository implements PdfOriginalRepository {
    private ModuleNotReadyException unavailable() { return new ModuleNotReadyException("profile PDF persistence (mysql required)"); }
    public void store(ProfileOwner owner, PdfOriginal original, byte[] content) { throw unavailable(); }
    public List<PdfOriginal> list(ProfileOwner owner) { throw unavailable(); }
    public Optional<byte[]> read(ProfileOwner owner, String importId) { throw unavailable(); }
    public boolean delete(ProfileOwner owner, String importId) { throw unavailable(); }
    public void deleteAll(ProfileOwner owner) { throw unavailable(); }
    public void moveGuestOriginals(String guestId, String userId) { throw unavailable(); }
}
