package com.jobassistant.modules.profile.service;

import com.jobassistant.modules.profile.api.ProfileOriginalTransfer;
import com.jobassistant.modules.profile.repository.PdfOriginalRepository;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component @Profile("mysql")
public class ProfileOriginalTransferService implements ProfileOriginalTransfer {
    private final PdfOriginalRepository originals;
    public ProfileOriginalTransferService(PdfOriginalRepository originals) { this.originals = originals; }
    @Override @Transactional(propagation = Propagation.MANDATORY)
    public void moveGuestOriginals(String guestId, String userId) { originals.moveGuestOriginals(guestId, userId); }
}
