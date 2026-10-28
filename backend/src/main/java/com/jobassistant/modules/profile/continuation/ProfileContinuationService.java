package com.jobassistant.modules.profile.continuation;

import com.jobassistant.modules.account.api.*;
import com.jobassistant.modules.account.api.orchestration.*;
import com.jobassistant.modules.account.api.orchestration.ContinuationMetadata.*;
import com.jobassistant.modules.profile.api.*;
import com.jobassistant.modules.profile.api.ProfileContinuationModels.*;
import com.jobassistant.modules.profile.repository.*;
import com.jobassistant.modules.profile.repository.JdbcProfileContinuationRepository.*;
import com.jobassistant.modules.profile.service.ProfileException;
import com.jobassistant.modules.profile.service.ProfileService;
import com.jobassistant.shared.error.ModuleNotReadyException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

/** Durable B facts and explicit migration choices; A owns authentication and orchestration metadata. */
@Service
public class ProfileContinuationService {
    private final AccountApi accounts;
    private final AccountWriteGuard guard;
    private final ProfileRepository profiles;
    private final ProfileService validation;
    private final ObjectProvider<JdbcProfileContinuationRepository> repositories;
    private final ObjectProvider<ProfileOriginalTransfer> originalTransfers;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();
    private static final Duration VALIDITY = Duration.ofMinutes(10);
    public ProfileContinuationService(AccountApi accounts,AccountWriteGuard guard,ProfileRepository profiles,ProfileService validation,
            ObjectProvider<JdbcProfileContinuationRepository> repositories,ObjectProvider<ProfileOriginalTransfer> originalTransfers,Clock clock) {
        this.accounts=accounts; this.guard=guard; this.profiles=profiles; this.validation=validation;
        this.repositories=repositories; this.originalTransfers=originalTransfers; this.clock=clock;
    }
    private JdbcProfileContinuationRepository store() {
        var repository=repositories.getIfAvailable();
        if(repository==null) throw new ModuleNotReadyException("profile continuation persistence (start with mysql)");
        return repository;
    }
    private Instant now() { return clock.instant().truncatedTo(ChronoUnit.MICROS); }
    private CurrentActor guestActor() {
        var actor=accounts.currentActor();
        if(actor==null||!"GUEST".equals(actor.kind())||actor.guest()==null||!actor.guest().expiresAt().isAfter(now()))
            throw new ProfileException(HttpStatus.UNAUTHORIZED,"PROFILE_GUEST_REQUIRED","请使用有效的游客空间保存资料。");
        return actor;
    }
    private String user() {
        var actor=accounts.currentActor();
        if(actor==null||!"USER".equals(actor.kind())||actor.user()==null) throw new ProfileException(HttpStatus.UNAUTHORIZED,"UNAUTHENTICATED","请先登录。");
        return actor.user().userId();
    }
    private void target(String userId) { if(!user().equals(userId)) throw missing(); }
    private ProfileException missing() { return new ProfileException(HttpStatus.NOT_FOUND,"PROFILE_CONTINUATION_NOT_FOUND","资料接续不存在或不属于当前身份。"); }
    private ProfileException stale() { return new ProfileException(HttpStatus.CONFLICT,"PROFILE_INSPECTION_STALE","资料或预检已变化，请重新预检后确认。"); }
    private ProfileException sourceStale() { return new ProfileException(HttpStatus.CONFLICT,"PROFILE_SOURCE_STALE","游客来源在认领前已变化，请重新保存并发起新的资料接续。"); }
    private ProfileException guestClosed() { return new ProfileException(HttpStatus.CONFLICT,"PROFILE_GUEST_CLOSED","游客资料已认领、失效或关闭，请使用账号资料。"); }
    private String secret() { byte[] bytes=new byte[32]; random.nextBytes(bytes); return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes); }
    private String hash(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch(NoSuchAlgorithmException impossible) { throw new IllegalStateException("SHA-256 unavailable",impossible); }
    }
    private boolean sameHash(String expected,String value) {
        return expected!=null&&value!=null&&value.matches("[A-Za-z0-9_-]{43}")&&MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII),hash(value).getBytes(StandardCharsets.US_ASCII));
    }
    private long revision(String value) {
        try { long revision=Long.parseLong(value); if(revision<1||!Long.toString(revision).equals(value)) throw missing(); return revision; }
        catch(NumberFormatException ex) { throw missing(); }
    }
    private ProfileDocument copy(ProfileDocument source,String id,long revision,List<String> keys) {
        return new ProfileDocument(id,revision,source.basics(),source.experiences(),source.preferences(),keys);
    }
    private Guest source(String guestId,boolean lock) { return store().guest(guestId,lock).orElseThrow(this::missing); }
    private void open(Guest guest) {
        if(guest.fenced()||guest.boundUserId()!=null||guest.document()==null||guest.expiresAt()==null||!guest.expiresAt().isAfter(now())) throw guestClosed();
    }

    /** Caller already acquired A's GUEST guard in its business transaction. */
    @Transactional(propagation=Propagation.MANDATORY)
    public void requireWritableGuest(String guestId,Instant guestExpiresAt) {
        if(guestId==null||guestId.isBlank()||guestExpiresAt==null||!guestExpiresAt.isAfter(now())) throw guestClosed();
        store().ensureGuest(guestId,ProfileDocument.empty(),guestExpiresAt);
        open(source(guestId,true));
    }
    public void requireReadableGuest(String guestId) { store().guest(guestId,false).ifPresent(this::open); }

    public ProfileDocument readDraft() {
        var guest=guestActor().guest(); var existing=store().guest(guest.guestId(),false);
        if(existing.isEmpty()) return ProfileDocument.empty();
        open(existing.get()); return existing.get().document();
    }
    @Transactional
    public ProfileDocument saveDraft(SaveDraft request) {
        var actor=guestActor().guest(); validation.validate(request.document());
        guard.requireActiveGuestForWrite(actor.guestId());
        requireWritableGuest(actor.guestId(),actor.expiresAt());
        var current=source(actor.guestId(),true);
        if(request.expectedRevision()!=current.revision()) throw ProfileException.conflict();
        var saved=copy(request.document(),current.draftId(),current.revision()+1,List.of()); validation.validate(saved);
        if(!store().saveGuest(actor.guestId(),current.revision(),saved)) throw ProfileException.conflict();
        return saved;
    }
    @Transactional
    public ReceiptResult issueReceipt(ReceiptRequest request) {
        var actor=guestActor().guest(); guard.requireActiveGuestForWrite(actor.guestId());
        var source=source(actor.guestId(),true); open(source);
        if(!source.draftId().equals(request.draftId())||source.revision()!=revision(request.revision())) throw stale();
        String credential=secret(); Instant expiry=now().plus(VALIDITY);
        if(actor.expiresAt().isBefore(expiry)) expiry=actor.expiresAt().truncatedTo(ChronoUnit.MICROS);
        store().insertReceipt(new Receipt(hash(credential),source.guestId(),source.draftId(),source.revision(),expiry,null,null));
        return new ReceiptResult(credential,expiry);
    }
    @Transactional
    public Review claimReceipt(String credential) {
        String user=user(); guard.requireActiveUserForWrite(user);
        if(credential==null||!credential.matches("[A-Za-z0-9_-]{43}")) throw missing();
        var initial=store().receipt(hash(credential),false).orElseThrow(this::missing);
        if(initial.userId()!=null) {
            if(!initial.userId().equals(user)) throw missing();
            return reviewOwned(initial.transferId(),user);
        }
        if(!initial.expiresAt().isAfter(now())) throw new ProfileException(HttpStatus.GONE,"PROFILE_RECEIPT_EXPIRED","登录接续凭据已过期，请在游客空间重新保存并发起。");
        // Lock order: A USER -> A GUEST -> B rows. Never mutate A's guest binding table.
        guard.requireActiveGuestForWrite(initial.guestId());
        var receipt=store().receipt(initial.hash(),true).orElseThrow(this::missing);
        if(receipt.userId()!=null) {
            if(!receipt.userId().equals(user)) throw missing();
            return reviewOwned(receipt.transferId(),user);
        }
        if(!receipt.expiresAt().isAfter(now())) throw stale();
        var guest=source(receipt.guestId(),true);
        if(guest.fenced()||guest.document()==null||!receipt.draftId().equals(guest.draftId())||receipt.revision()!=guest.revision()) throw stale();
        if(guest.boundUserId()!=null&&!guest.boundUserId().equals(user)) throw missing();
        var existing=store().transferForGuest(guest.guestId());
        Transfer transfer;
        if(existing.isPresent()) {
            transfer=existing.get(); verifyTuple(transfer,guest.guestId(),guest.draftId(),guest.revision(),user);
        } else {
            transfer=new Transfer(UUID.randomUUID().toString(),guest.guestId(),guest.draftId(),guest.revision(),user,"PROFILE",null,false,null);
            store().insertTransfer(transfer);
        }
        store().bind(guest.guestId(),user); store().claimReceipt(receipt.hash(),user,transfer.id());
        if(transfer.inspectionId()==null&&!transfer.completed()) inspectCore(transfer);
        return reviewOwned(transfer.id(),user);
    }

    /** A may explicitly validate a GUEST while the delegated thread currently contains a USER. */
    public DraftReference validateDraft(CurrentActor actor,DraftReference draft) {
        if(actor==null||draft==null||draft.draftId()==null) throw missing();
        if("GUEST".equals(actor.kind())&&actor.guest()!=null) {
            if(!actor.guest().expiresAt().isAfter(now())) throw missing();
            var source=source(actor.guest().guestId(),false); open(source);
            if(!draft.draftId().equals(source.draftId())||source.revision()!=revision(draft.revision())) throw stale();
        } else if("USER".equals(actor.kind())&&actor.user()!=null) {
            var document=profiles.find(actor.user().userId()).orElseThrow(this::missing);
            if(!draft.draftId().equals(document.profileId())||document.revision()!=revision(draft.revision())) throw stale();
        } else throw missing();
        return draft;
    }
    private void verifyTuple(Transfer transfer,String guest,String draft,long sourceRevision,String user) {
        if(!transfer.guestId().equals(guest)||!transfer.draftId().equals(draft)||transfer.sourceRevision()!=sourceRevision||!transfer.userId().equals(user)) throw missing();
    }
    private Transfer portTransfer(ProfileTransferContext context) {
        if(context==null||context.source()==null||context.transferId()==null||context.transferId().isBlank()||context.transferId().length()>100) throw missing();
        target(context.targetUserId()); guard.requireActiveUserForWrite(context.targetUserId());
        long sourceRevision=revision(context.source().revision());
        var guest=source(context.sourceGuestId(),true);
        if(guest.fenced()||guest.document()==null||!context.source().draftId().equals(guest.draftId())) throw missing();
        if(guest.boundUserId()!=null&&!guest.boundUserId().equals(context.targetUserId())) throw missing();
        if(guest.revision()!=sourceRevision) throw sourceStale();
        var existing=store().transfer(context.transferId(),true);
        if(existing.isPresent()) {
            verifyTuple(existing.get(),context.sourceGuestId(),context.source().draftId(),sourceRevision,context.targetUserId()); return existing.get();
        }
        if(store().transferForGuest(context.sourceGuestId()).isPresent()) throw missing();
        var transfer=new Transfer(context.transferId(),context.sourceGuestId(),context.source().draftId(),sourceRevision,context.targetUserId(),"ACCOUNT",null,false,null);
        store().insertTransfer(transfer); store().bind(guest.guestId(),context.targetUserId()); return transfer;
    }
    @Transactional
    public ProfileInspection inspect(ProfileTransferContext context) {
        var transfer=portTransfer(context);
        if(transfer.completed()) return completedInspection(transfer);
        return inspectCore(transfer);
    }
    private ProfileInspection completedInspection(Transfer transfer) {
        // A may have timed out after B committed. Reinspection must expose READY metadata,
        // never force another merge choice or return an already-expired inspection.
        var current=profiles.find(transfer.userId());
        var inspection=new Inspection(UUID.randomUUID().toString(),transfer.id(),transfer.sourceRevision(),
            current.map(ProfileDocument::profileId).orElse(null),current.map(ProfileDocument::revision).orElse(0L),
            "READY",now().plus(VALIDITY),null,"MERGE",null,0,profiles.generation(transfer.userId()));
        store().insertInspection(inspection); return metadata(inspection);
    }
    private ProfileInspection inspectCore(Transfer transfer) {
        var guest=source(transfer.guestId(),true);
        if(guest.fenced()||guest.document()==null||!transfer.userId().equals(guest.boundUserId())) throw missing();
        var target=profiles.find(transfer.userId());
        String state=guest.revision()!=transfer.sourceRevision()?"STALE":target.isPresent()?"CONFLICT":"READY";
        var difference=target.map(document->difference(document,guest.document())).orElse(null);
        var inspection=new Inspection(UUID.randomUUID().toString(),transfer.id(),guest.revision(),target.map(ProfileDocument::profileId).orElse(null),
            target.map(ProfileDocument::revision).orElse(0L),state,now().plus(VALIDITY),null,"READY".equals(state)?"MERGE":null,
            difference==null?null:String.join(",",difference.affectedSections()),difference==null?0:difference.itemCount(),profiles.generation(transfer.userId()));
        store().insertInspection(inspection); return metadata(inspection);
    }
    private String targetRevision(Inspection inspection) { return (inspection.targetProfileId()==null?"NONE":inspection.targetProfileId())+":"+inspection.targetRevision()+":"+inspection.targetGeneration(); }
    private ProfileInspection metadata(Inspection inspection) {
        ConflictSummary summary="CONFLICT".equals(inspection.state())?new ConflictSummary(inspection.affectedSections()==null||inspection.affectedSections().isEmpty()?List.of():List.of(inspection.affectedSections().split(",")),inspection.itemCount()):null;
        return new ProfileInspection(inspection.id(),InspectionState.valueOf(inspection.state()),Long.toString(inspection.sourceRevision()),targetRevision(inspection),inspection.expiresAt(),summary);
    }
    public Review review(String transferId) { return reviewOwned(transferId,user()); }
    private Review reviewOwned(String id,String user) {
        var transfer=store().transfer(id,false).orElseThrow(this::missing); if(!transfer.userId().equals(user)) throw missing();
        var guest=source(transfer.guestId(),false); if(guest.document()==null||!user.equals(guest.boundUserId())) throw missing();
        var inspection=store().inspection(transfer.inspectionId());
        return new Review(transfer.id(),transfer.inspectionId(),inspection.map(Inspection::expiresAt).orElse(null),guest.document(),
            profiles.find(user).orElseGet(ProfileDocument::empty),transfer.completed(),transfer.result(),transfer.origin());
    }
    public List<TransferSummary> pending() {
        return store().transfers(user()).stream().map(t->new TransferSummary(t.id(),t.inspectionId(),store().inspection(t.inspectionId()).map(Inspection::expiresAt).orElse(null),t.completed(),t.origin())).toList();
    }
    @Transactional
    public Review reinspect(String id) {
        String user=user(); guard.requireActiveUserForWrite(user);
        var transfer=store().transfer(id,true).orElseThrow(this::missing); if(!transfer.userId().equals(user)) throw missing();
        if("ACCOUNT".equals(transfer.origin())) throw new ProfileException(HttpStatus.CONFLICT,"PROFILE_ACCOUNT_FLOW_REQUIRED","请通过账号接续流程重新预检，避免两端预检标识不一致。");
        if(!transfer.completed()) inspectCore(transfer); return reviewOwned(id,user);
    }
    @Transactional
    public ResolutionResult resolve(String id,ResolutionRequest request) {
        String user=user(); guard.requireActiveUserForWrite(user);
        var transfer=store().transfer(id,true).orElseThrow(this::missing); if(!transfer.userId().equals(user)) throw missing();
        var inspection=currentInspection(transfer,request.inspectionId());
        if(transfer.completed()||!List.of("READY","CONFLICT").contains(inspection.state())||request.strategy()==null) throw stale();
        currentBasis(transfer,inspection);
        String token=secret(); store().resolution(inspection.id(),hash(token),request.strategy().name()); return new ResolutionResult(token);
    }
    private Inspection currentInspection(Transfer transfer,String id) {
        if(id==null||!id.equals(transfer.inspectionId())) throw stale();
        var inspection=store().inspection(id).orElseThrow(this::stale);
        if(!inspection.transferId().equals(transfer.id())||!inspection.expiresAt().isAfter(now())||"STALE".equals(inspection.state())) throw stale();
        return inspection;
    }
    private void currentBasis(Transfer transfer,Inspection inspection) {
        var source=source(transfer.guestId(),true);
        if(source.fenced()||source.document()==null||!transfer.userId().equals(source.boundUserId())||!transfer.draftId().equals(source.draftId())) throw missing();
        if(source.revision()!=transfer.sourceRevision()||source.revision()!=inspection.sourceRevision()) throw sourceStale();
        var current=profiles.find(transfer.userId());
        if(!Objects.equals(inspection.targetProfileId(),current.map(ProfileDocument::profileId).orElse(null))||inspection.targetRevision()!=current.map(ProfileDocument::revision).orElse(0L)||inspection.targetGeneration()!=profiles.generation(transfer.userId())) throw stale();
    }
    @Transactional
    public ProfileApplyResult apply(ProfileApplyContext context) {
        if(context==null||context.transfer()==null||context.transfer().source()==null) throw missing();
        target(context.transfer().targetUserId()); guard.requireActiveUserForWrite(context.transfer().targetUserId());
        var transfer=store().transfer(context.transfer().transferId(),true).orElseThrow(this::missing);
        verifyTuple(transfer,context.transfer().sourceGuestId(),context.transfer().source().draftId(),revision(context.transfer().source().revision()),context.transfer().targetUserId());
        if(transfer.completed()) return new ProfileApplyResult(ProfileApplyState.COMPLETED,new ProfileReference(transfer.result().profileId(),Long.toString(transfer.result().revision())),null);
        Inspection inspection;
        try {
            inspection=currentInspection(transfer,context.inspectionId()); currentBasis(transfer,inspection);
            if(!Long.toString(inspection.sourceRevision()).equals(context.sourceRevision())||!targetRevision(inspection).equals(context.targetRevision())) throw stale();
            if(inspection.resolutionHash()!=null) {
                if(!sameHash(inspection.resolutionHash(),context.resolutionToken())) throw stale();
            } else {
                if("CONFLICT".equals(inspection.state())||context.resolutionToken()!=null) throw stale();
            }
        } catch(ProfileException stale) {
            if(stale.status()==HttpStatus.CONFLICT) return new ProfileApplyResult(ProfileApplyState.RETRY_REQUIRED,null,stale.code());
            throw stale;
        }
        var source=source(transfer.guestId(),true).document();
        var target=profiles.find(transfer.userId());
        var current=target.orElseGet(ProfileDocument::empty);
        ProfileTransferApi.Strategy strategy=ProfileTransferApi.Strategy.valueOf(inspection.strategy());
        var saved=merged(current,source,strategy); validation.validate(saved);
        profiles.save(transfer.userId(),current.revision(),saved);
        var originals=originalTransfers.getIfAvailable(); if(originals==null) throw new ModuleNotReadyException("profile original transfer");
        originals.moveGuestOriginals(transfer.guestId(),transfer.userId());
        store().completed(transfer.id(),saved);
        return new ProfileApplyResult(ProfileApplyState.COMPLETED,new ProfileReference(saved.profileId(),Long.toString(saved.revision())),null);
    }
    @Transactional
    public Review applyIndependent(String id,ApplyRequest request) {
        String user=user();
        // Acquire A's USER fence before any consistent read creates a MySQL transaction snapshot.
        // Otherwise a concurrent create-and-clear can leave an old NONE/epoch basis visible after the lock wait.
        guard.requireActiveUserForWrite(user);
        var transfer=store().transfer(id,false).orElseThrow(this::missing);
        if(!transfer.userId().equals(user)) throw missing();
        if(!"PROFILE".equals(transfer.origin())) throw new ProfileException(HttpStatus.CONFLICT,"PROFILE_ACCOUNT_FLOW_REQUIRED","请通过账号接续流程提交此任务。");
        var inspection=store().inspection(request.inspectionId()).orElseThrow(this::stale);
        var context=new ProfileApplyContext(new ProfileTransferContext(id,transfer.guestId(),user,new DraftReference(transfer.draftId(),Long.toString(transfer.sourceRevision()))),
            request.inspectionId(),Long.toString(inspection.sourceRevision()),targetRevision(inspection),request.resolutionToken());
        var result=apply(context);
        if(result.state()!=ProfileApplyState.COMPLETED) { if("PROFILE_SOURCE_STALE".equals(result.errorCode())) throw sourceStale(); throw stale(); }
        return reviewOwned(id,user);
    }
    private ProfileDocument merged(ProfileDocument current,ProfileDocument source,ProfileTransferApi.Strategy strategy) {
        boolean replace=current.revision()==0||strategy==ProfileTransferApi.Strategy.REPLACE;
        var entries=new ArrayList<>(replace?List.<ProfileDocument.Experience>of():current.experiences());
        var ids=new HashSet<String>(); entries.forEach(e->ids.add(e.factId()));
        for(var entry:source.experiences()) {
            if(!replace&&entries.stream().anyMatch(e->sameFacts(e,entry))) continue;
            String id=ids.contains(entry.factId())?UUID.randomUUID().toString():entry.factId(); ids.add(id);
            entries.add(new ProfileDocument.Experience(id,entry.module(),entry.customModule(),entry.title(),entry.organization(),entry.startDate(),entry.endDate(),entry.originalText(),entry.confirmed(),entry.mastery(),entry.source()));
        }
        return new ProfileDocument(current.profileId(),current.revision()+1,replace?source.basics():current.basics(),entries,replace?source.preferences():current.preferences(),current.migrationKeys());
    }
    private boolean sameFacts(ProfileDocument.Experience a,ProfileDocument.Experience b) {
        return a.module()==b.module()&&a.customModule().equals(b.customModule())&&a.title().equals(b.title())&&a.organization().equals(b.organization())
            &&a.startDate().equals(b.startDate())&&a.endDate().equals(b.endDate())&&a.originalText().equals(b.originalText())&&a.confirmed()==b.confirmed()&&a.mastery()==b.mastery();
    }
    private ConflictSummary difference(ProfileDocument account,ProfileDocument guest) {
        var sections=new LinkedHashSet<String>(); int count=0;
        if(!account.basics().equals(guest.basics())) { sections.add("basics"); count++; }
        if(!account.preferences().equals(guest.preferences())) { sections.add("preferences"); count++; }
        // Count the differing basic/preference groups and facts present on only one side.
        // Stable metadata goes to A, never names, descriptions, source excerpts or custom labels.
        for(var entry:guest.experiences()) if(account.experiences().stream().noneMatch(existing->sameFacts(existing,entry))) { sections.add(entry.module().name()); count++; }
        for(var entry:account.experiences()) if(guest.experiences().stream().noneMatch(existing->sameFacts(existing,entry))) { sections.add(entry.module().name()); count++; }
        return new ConflictSummary(List.copyOf(sections),count);
    }

    /** Called only inside A's signed deletion transaction. B-bound USER ownership takes precedence over a conflicting external list. */
    @Transactional(propagation=Propagation.MANDATORY)
    public List<String> guestIdsForUser(String userId,List<String> sourceGuestIds) {
        var ids=new LinkedHashSet<>(store().guestIds(userId));
        if(sourceGuestIds!=null) for(String id:sourceGuestIds) {
            var row=store().guest(id,false);
            if(row.isEmpty()||row.get().boundUserId()==null||userId.equals(row.get().boundUserId())) ids.add(id);
        }
        return List.copyOf(ids);
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void fenceGuestDraftsForDeletion(String userId,List<String> sourceGuestIds) { for(String id:guestIdsForUser(userId,sourceGuestIds)) store().fence(id); }
    @Transactional(propagation=Propagation.MANDATORY)
    public void deleteContinuationDataForAccount(String userId,List<String> sourceGuestIds) {
        var ids=guestIdsForUser(userId,sourceGuestIds);
        for(String id:ids) { store().fence(id); store().eraseGuest(id); }
        store().deleteTransfers(userId);
    }
}
