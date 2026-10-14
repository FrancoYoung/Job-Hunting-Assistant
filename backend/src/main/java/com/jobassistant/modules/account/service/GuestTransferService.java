package com.jobassistant.modules.account.service;

import org.springframework.stereotype.Service;
import com.jobassistant.modules.account.continuation.service.ContinuationService;
import com.jobassistant.modules.account.continuation.web.ContinuationViews.*;

/** Owner A: coordinates durable metadata; B owns fact inspection and migration. */
@Service
public class GuestTransferService {
    private final ContinuationService continuations;
    public GuestTransferService(ContinuationService continuations) { this.continuations=continuations; }
    public TransferView inspect(String transferId) { return continuations.inspect(transferId); }
    public TransferView apply(String transferId,String inspectionId,String resolutionToken) { return continuations.apply(transferId,inspectionId,resolutionToken); }
    public TransferView retry(String transferId) { return continuations.retry(transferId); }
}
