package com.jobassistant.modules.account.continuation.service;

import com.jobassistant.modules.account.api.*;
import com.jobassistant.modules.account.api.orchestration.*;
import com.jobassistant.modules.account.api.orchestration.ContinuationMetadata.*;
import com.jobassistant.modules.account.continuation.domain.ContinuationRecords.*;
import com.jobassistant.modules.account.continuation.repository.JdbcContinuationRepository;
import com.jobassistant.modules.account.continuation.web.ContinuationViews.*;
import com.jobassistant.modules.account.domain.AccountGuest;
import com.jobassistant.modules.account.repository.GuestRepository;
import com.jobassistant.modules.account.service.AccountException;
import com.jobassistant.modules.account.service.GuestIdentityService;
import com.jobassistant.shared.error.ModuleNotReadyException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Durable A-only orchestration. The B/C integration ports have no production fallback implementations. */
@Service
public class ContinuationService {
    private final AccountApi accounts;
    private final AccountWriteGuard guard;
    private final GuestRepository guests;
    private final GuestIdentityService identities;
    private final ObjectProvider<JdbcContinuationRepository> stores;
    private final ObjectProvider<PlatformTransactionManager> managers;
    private final ObjectProvider<ProfileContinuationParticipant> profiles;
    private final ObjectProvider<TargetContinuationParticipant> targets;
    private final Clock clock;
    private final ContinuationParticipantInvoker invoker;
    private static final Duration LEASE = Duration.ofSeconds(60);

    public ContinuationService(AccountApi accounts, AccountWriteGuard guard, GuestRepository guests, GuestIdentityService identities,
        ObjectProvider<JdbcContinuationRepository> stores, ObjectProvider<PlatformTransactionManager> managers,
        ObjectProvider<ProfileContinuationParticipant> profiles, ObjectProvider<TargetContinuationParticipant> targets, Clock clock,ContinuationParticipantInvoker invoker) {
        this.accounts=accounts; this.guard=guard; this.guests=guests; this.identities=identities; this.stores=stores;
        this.managers=managers; this.profiles=profiles; this.targets=targets; this.clock=clock; this.invoker=invoker;
    }
    public Capabilities capabilities() {
        boolean b=profiles.orderedStream().count()==1, c=targets.orderedStream().count()==1;
        return new Capabilities(b,c,b&&c&&stores.getIfAvailable()!=null&&managers.getIfAvailable()!=null);
    }
    private ProfileContinuationParticipant profile() {
        var all=profiles.orderedStream().toList(); if(all.size()!=1) throw dependency(); return all.get(0);
    }
    private TargetContinuationParticipant targetParticipant() {
        var all=targets.orderedStream().toList(); if(all.size()!=1) throw dependency(); return all.get(0);
    }
    private JdbcContinuationRepository store() {
        var store=stores.getIfAvailable(); if(store==null) throw new ModuleNotReadyException("account continuation persistence"); return store;
    }
    private Instant now() { return clock.instant().truncatedTo(ChronoUnit.MICROS); }
    private <T> T transaction(Supplier<T> work) {
        var manager=managers.getIfAvailable(); if(manager==null) throw new ModuleNotReadyException("account continuation persistence");
        return new TransactionTemplate(manager).execute(status -> work.get());
    }
    private CurrentActor user() { CurrentActor actor=accounts.currentActor(); if(!"USER".equals(actor.kind())) throw AccountException.unauthenticated(); return actor; }
    public IntentView create(String route,String action,String draftId,String draftRevision,String targetId,String targetRevision) {
        CurrentActor actor=accounts.currentActor();
        if(!"ResumeEditorPage".equals(route)||!"GENERATE_RESUME".equals(action)) throw invalid("routeName","不支持此接续目的地");
        DraftReference draft=new DraftReference(reference(draftId,"draftId"),reference(draftRevision,"draftRevision"));
        profile(); targetParticipant();
        TargetReference target=validatedTarget(actor,new TargetReference(reference(targetId,"targetId"),reference(targetRevision,"targetRevision"),null));
        validatedDraft(actor,draft);
        Instant now=now();
        Intent created=new Intent(UUID.randomUUID().toString(),actor.kind(),actor.guest()==null?null:actor.guest().guestId(),
            actor.user()==null?null:actor.user().userId(),route,action,draft.draftId(),draft.revision(),target.targetId(),target.revision(),
            target.displayName(),1,null,now.plus(Duration.ofMinutes(30)),now);
        transaction(() -> {
            if("USER".equals(actor.kind())) guard.requireActiveUserForWrite(actor.user().userId());
            else {
                AccountGuest guest=guests.findByIdForUpdate(actor.guest().guestId()).orElseThrow(ContinuationService::notFound);
                if(!guest.isActiveAt(now())) throw AccountException.unauthenticated();
            }
            store().insertIntent(created); return null;
        });
        return view(created);
    }
    public IntentView read(String id,HttpServletRequest request) {
        Intent intent=ownedIntent(id,accounts.currentActor(),request); return view(intent);
    }
    public IntentView claim(String id,HttpServletRequest request,HttpServletResponse response) {
        CurrentActor actor=user(); String userId=actor.user().userId();
        Intent initial=ownedIntent(id,actor,request);
        if("USER".equals(initial.sourceKind())) return view(initial);
        if(initial.transferId()!=null) return view(initial);
        fresh(initial); profile(); targetParticipant(); // Missing providers must not consume the guest credential.
        AccountGuest source=guests.findById(initial.guestId()).orElseThrow(ContinuationService::notFound);
        if(source.isActiveAt(now())) {
            AccountGuest proof=identities.getCurrentGuest(request).orElseThrow(ContinuationService::notFound);
            if(!source.guestId().equals(proof.guestId())) throw notFound();
            CurrentActor sourceActor=CurrentActor.forGuest(new CurrentGuest(source.guestId(),source.expiresAt()));
            validatedDraft(sourceActor,new DraftReference(initial.draftId(),initial.draftRevision()));
            validatedTarget(sourceActor,new TargetReference(initial.targetId(),initial.targetRevision(),initial.targetDisplayName()));
        } else if(!"BOUND".equals(source.status())||!userId.equals(source.boundUserId())) throw notFound();
        Intent claimed=transaction(() -> {
            guard.requireActiveUserForWrite(userId);
            AccountGuest guest=guests.findByIdForUpdate(initial.guestId()).orElseThrow(ContinuationService::notFound);
            Intent current=store().intent(id,true).orElseThrow(ContinuationService::notFound); fresh(current);
            if(current.userId()!=null&&!current.userId().equals(userId)) throw notFound();
            if("BOUND".equals(guest.status())) {
                if(!userId.equals(guest.boundUserId())) throw notFound();
            } else if(!guest.isActiveAt(now())||!guests.bindActive(guest.guestId(),userId,guest.rowVersion(),now())) throw notFound();
            Transfer transfer=store().transferByGuest(guest.guestId()).orElse(null);
            if(transfer==null) {
                String transferId=UUID.randomUUID().toString();
                store().insertTransfer(transferId,guest.guestId(),userId,current.draftId(),current.draftRevision());
                transfer=store().transfer(transferId,false).orElseThrow();
            }
            if(!transfer.userId().equals(userId)) throw notFound();
            if(!transfer.draftId().equals(current.draftId())||!transfer.draftRevision().equals(current.draftRevision()))
                throw new ContinuationHttpException(HttpStatus.CONFLICT,"REVISION_CONFLICT","同一游客资料来源已变化，请由经历模块重新核对",null);
            store().claimIntent(id,userId,transfer.transferId()); return store().intent(id,false).orElseThrow();
        });
        identities.clearGuestCookie(response);
        return view(claimed);
    }
    public TransferView transfer(String id) { return view(ownedTransfer(id,user().user().userId())); }
    public TransferView inspect(String id) {
        String userId=user().user().userId(); Transfer initial=ownedTransfer(id,userId);
        if("COMPLETED".equals(initial.state())) return view(initial);
        ProfileContinuationParticipant participant=requiredProfile(initial);
        String token=UUID.randomUUID().toString();
        Transfer work=transaction(() -> {
            guard.requireActiveUserForWrite(userId); Transfer locked=ownedTransfer(id,userId,true);
            if(!store().beginTransfer(id,"CHECKING",token,now().plus(LEASE),now(),null)) throw busy();
            return locked;
        });
        ProfileInspection result;
        try { result=invoker.invoke(() -> participant.inspect(context(work))); validateInspection(work,result); }
        catch(RuntimeException failure) { var safe=safeFailure(failure); transferFailure(work,token,safe.code()); throw safe; }
        transaction(() -> {
            guard.requireActiveUserForWrite(work.userId());
            String sections=result.conflictSummary()==null?null:String.join(",",result.conflictSummary().affectedSections());
            if(!store().inspected(id,token,result,sections,now())) throw busy(); return null;
        });
        TransferView view=view(ownedTransfer(id,userId));
        if(result.state()==InspectionState.CONFLICT) throw new ContinuationHttpException(HttpStatus.CONFLICT,"TRANSFER_CONFLICT","请通过经历模块选择资料处理方式",view);
        if(result.state()==InspectionState.STALE) throw new ContinuationHttpException(HttpStatus.CONFLICT,"REVISION_CONFLICT","资料版本已变化，请重新核对",view);
        return view;
    }
    public TransferView apply(String id,String inspectionId,String resolutionToken) {
        reference(inspectionId,"inspectionId"); if(resolutionToken!=null) opaqueToken(resolutionToken);
        String userId=user().user().userId(); Transfer initial=ownedTransfer(id,userId);
        if("COMPLETED".equals(initial.state())) return view(initial);
        requiredProfile(initial); validateApproval(initial,inspectionId,resolutionToken,true);
        return runApply(initial,resolutionToken);
    }
    public TransferView retry(String id) {
        Transfer current=ownedTransfer(id,user().user().userId());
        if("COMPLETED".equals(current.state())) return view(current);
        requiredProfile(current);
        if("CHECKING".equals(current.state())||current.inspectionId()==null||"STALE".equals(current.inspectionState())) return inspect(id);
        if("CONFLICT".equals(current.inspectionState())&&current.resolutionToken()==null) throw new ContinuationHttpException(
            HttpStatus.CONFLICT,"TRANSFER_CONFLICT","需要经历模块提供已确认的处理凭据",view(current));
        return runApply(current,current.resolutionToken());
    }
    private TransferView runApply(Transfer initial,String resolutionToken) {
        ProfileContinuationParticipant participant=requiredProfile(initial); String token=UUID.randomUUID().toString();
        Transfer work=transaction(() -> {
            guard.requireActiveUserForWrite(initial.userId()); Transfer locked=ownedTransfer(initial.transferId(),initial.userId(),true);
            validateApproval(locked,initial.inspectionId(),resolutionToken,locked.attempts()==0||"READY".equals(locked.state())||"NEEDS_RESOLUTION".equals(locked.state()));
            if(!store().beginTransfer(locked.transferId(),"RUNNING",token,now().plus(LEASE),now(),resolutionToken)) throw busy(); return locked;
        });
        ProfileApplyResult result;
        try { result=invoker.invoke(() -> participant.apply(new ProfileApplyContext(context(work),work.inspectionId(),work.sourceRevision(),work.targetRevision(),resolutionToken))); validateApply(result); }
        catch(RuntimeException failure) { var safe=safeFailure(failure); transferFailure(work,token,safe.code()); throw safe; }
        transaction(() -> {
            guard.requireActiveUserForWrite(work.userId()); if(!store().applied(work.transferId(),token,result,now())) throw busy(); return null;
        });
        return view(ownedTransfer(work.transferId(),work.userId()));
    }
    public IntentView continueTarget(String id,long expectedVersion,HttpServletRequest request) {
        CurrentActor actor=user(); Intent initial=ownedIntent(id,actor,request); fresh(initial); version(initial,expectedVersion);
        if("GUEST".equals(initial.sourceKind())&&(initial.transferId()==null||!"COMPLETED".equals(store().transfer(initial.transferId(),false).orElseThrow().state())))
            throw new ContinuationHttpException(HttpStatus.CONFLICT,"PROFILE_NOT_READY","请先完成资料接续",view(initial));
        Target prior=store().target(id,expectedVersion).orElseThrow(); if("READY".equals(prior.state())) return view(initial);
        TargetContinuationParticipant participant;
        try { participant=targetParticipant(); }
        catch(ContinuationHttpException missing) { transaction(() -> { guard.requireActiveUserForWrite(actor.user().userId()); store().blockTarget(id,expectedVersion); return null; }); throw missing; }
        String token=UUID.randomUUID().toString();
        Intent work=transaction(() -> {
            guard.requireActiveUserForWrite(actor.user().userId()); Intent locked=store().intent(id,true).orElseThrow(ContinuationService::notFound);
            version(locked,expectedVersion); fresh(locked);
            if(!store().beginTarget(id,expectedVersion,token,now().plus(LEASE),now())) throw busy(); return locked;
        });
        TargetContinuationResult result;
        try {
            result=invoker.invoke(() -> participant.continueTarget(new TargetContinuationContext(id+":"+expectedVersion,id,expectedVersion,
                work.guestId(),actor.user().userId(),new TargetReference(work.targetId(),work.targetRevision(),work.targetDisplayName()))));
            validateTargetResult(result);
        } catch(RuntimeException failure) {
            var safe=safeFailure(failure);
            transaction(() -> { guard.requireActiveUserForWrite(actor.user().userId()); store().targetFailure(id,expectedVersion,token,safe.code()); return null; }); throw safe;
        }
        transaction(() -> {
            guard.requireActiveUserForWrite(actor.user().userId());
            if(!store().targetFinished(id,expectedVersion,token,result,now())) throw new ContinuationHttpException(HttpStatus.CONFLICT,"REVISION_CONFLICT","岗位选择已更新，请读取最新状态",null);
            return null;
        });
        return view(store().intent(id,false).orElseThrow());
    }
    public IntentView updateTarget(String id,String targetId,String revision,long expectedVersion,HttpServletRequest request) {
        CurrentActor actor=user(); Intent initial=ownedIntent(id,actor,request);
        requireClaimedOwner(initial,actor.user().userId()); fresh(initial); version(initial,expectedVersion);
        TargetReference target=validatedTarget(actor,new TargetReference(reference(targetId,"targetId"),reference(revision,"targetRevision"),null));
        Intent updated=transaction(() -> {
            guard.requireActiveUserForWrite(actor.user().userId()); Intent locked=store().intent(id,true).orElseThrow(ContinuationService::notFound);
            // Provider validation happens outside this transaction; it cannot authorize a later owner.
            requireClaimedOwner(locked,actor.user().userId());
            version(locked,expectedVersion); fresh(locked); store().updateTarget(id,expectedVersion,target); return store().intent(id,false).orElseThrow();
        }); return view(updated);
    }
    private static void requireClaimedOwner(Intent intent,String userId) {
        if(intent.userId()==null) throw new ContinuationHttpException(HttpStatus.CONFLICT,"INTENT_NOT_CLAIMED","请先认领接续入口，再更新目标岗位",null);
        if(!userId.equals(intent.userId())) throw notFound();
    }
    private Intent ownedIntent(String id,CurrentActor actor,HttpServletRequest request) {
        reference(id,"intentId"); Intent intent=store().intent(id,false).orElseThrow(ContinuationService::notFound);
        if("GUEST".equals(actor.kind())&&"GUEST".equals(intent.sourceKind())&&intent.userId()==null&&actor.guest().guestId().equals(intent.guestId())) return intent;
        if("USER".equals(actor.kind())) {
            String userId=actor.user().userId(); if(userId.equals(intent.userId())) return intent;
            if("GUEST".equals(intent.sourceKind())&&intent.userId()==null) {
                AccountGuest guest=guests.findById(intent.guestId()).orElse(null);
                if(guest!=null&&"BOUND".equals(guest.status())&&userId.equals(guest.boundUserId())) return intent;
                if(identities.getCurrentGuest(request).filter(g -> intent.guestId().equals(g.guestId())).isPresent()) return intent;
            }
        } throw notFound();
    }
    private Transfer ownedTransfer(String id,String userId) { return ownedTransfer(id,userId,false); }
    private Transfer ownedTransfer(String id,String userId,boolean lock) {
        reference(id,"transferId"); Transfer transfer=store().transfer(id,lock).orElseThrow(ContinuationService::notFound);
        if(!transfer.userId().equals(userId)) throw notFound(); return transfer;
    }
    private ProfileContinuationParticipant requiredProfile(Transfer transfer) {
        try { return profile(); }
        catch(ContinuationHttpException missing) { transaction(() -> { guard.requireActiveUserForWrite(transfer.userId()); store().blockTransfer(transfer.transferId()); return null; }); throw missing; }
    }
    private void transferFailure(Transfer transfer,String token,String code) {
        transaction(() -> { guard.requireActiveUserForWrite(transfer.userId()); store().transferFailure(transfer.transferId(),token,code); return null; });
    }
    private DraftReference validatedDraft(CurrentActor actor,DraftReference draft) {
        ProfileContinuationParticipant participant=profile(); DraftReference result=invoker.invoke(() -> participant.validateDraft(actor,draft));
        if(result==null||!draft.equals(result)) throw participantFailed(); return result;
    }
    private TargetReference validatedTarget(CurrentActor actor,TargetReference target) {
        TargetContinuationParticipant participant=targetParticipant(); TargetReference result=invoker.invoke(() -> participant.validateTarget(actor,target));
        try { validateReference(result); } catch(RuntimeException invalid) { throw participantFailed(); }
        if(!target.targetId().equals(result.targetId())||!target.revision().equals(result.revision())) throw participantFailed(); return result;
    }
    private static ProfileTransferContext context(Transfer transfer) {
        return new ProfileTransferContext(transfer.transferId(),transfer.guestId(),transfer.userId(),new DraftReference(transfer.draftId(),transfer.draftRevision()));
    }
    private void validateInspection(Transfer transfer,ProfileInspection r) {
        if(r==null||r.state()==null) throw participantFailed(); reference(r.inspectionId(),"inspectionId"); reference(r.sourceRevision(),"sourceRevision"); reference(r.targetRevision(),"targetRevision");
        if(r.expiresAt()==null||!r.expiresAt().isAfter(now())||r.expiresAt().isAfter(now().plus(Duration.ofMinutes(30)))) throw participantFailed();
        if(r.state()!=InspectionState.STALE&&!transfer.draftRevision().equals(r.sourceRevision())) throw participantFailed();
        if(r.state()==InspectionState.CONFLICT&&r.conflictSummary()==null) throw participantFailed();
        if(r.state()==InspectionState.READY&&r.conflictSummary()!=null) throw participantFailed();
        if(r.conflictSummary()!=null) {
            if(r.conflictSummary().affectedSections()==null||r.conflictSummary().affectedSections().size()>20||r.conflictSummary().itemCount()<0||r.conflictSummary().itemCount()>10000) throw participantFailed();
            for(String section:r.conflictSummary().affectedSections()) if(section==null||!section.matches("[A-Za-z0-9_.:-]{1,64}")) throw participantFailed();
        }
    }
    private static void validateApply(ProfileApplyResult result) {
        if(result==null||result.state()==null) throw participantFailed(); safeError(result.errorCode());
        if(result.state()==ProfileApplyState.COMPLETED) {
            if(result.profile()==null||result.errorCode()!=null) throw participantFailed(); reference(result.profile().profileId(),"profileId"); reference(result.profile().revision(),"profileRevision");
        } else if(result.profile()!=null) throw participantFailed();
    }
    private static void validateTargetResult(TargetContinuationResult result) {
        if(result==null||result.state()==null) throw participantFailed(); safeError(result.errorCode());
        if(result.state()==TargetResultState.READY) { if(result.errorCode()!=null) throw participantFailed(); validateReference(result.target()); } else if(result.target()!=null) throw participantFailed();
    }
    private static void validateReference(TargetReference r) {
        if(r==null) throw participantFailed(); reference(r.targetId(),"targetId"); reference(r.revision(),"targetRevision");
        if(r.displayName()==null||r.displayName().isBlank()||r.displayName().length()>160||r.displayName().chars().anyMatch(Character::isISOControl)) throw participantFailed();
    }
    private void validateApproval(Transfer transfer,String inspectionId,String token,boolean checkExpiry) {
        if(transfer.inspectionId()==null||!transfer.inspectionId().equals(inspectionId)||"STALE".equals(transfer.inspectionState())
            ||(checkExpiry&&(transfer.inspectionExpiresAt()==null||!transfer.inspectionExpiresAt().isAfter(now()))))
            throw new ContinuationHttpException(HttpStatus.CONFLICT,"REVISION_CONFLICT","预检已变化或过期，请重新检查",view(transfer));
        if("CONFLICT".equals(transfer.inspectionState())&&(token==null||token.isBlank())) throw new ContinuationHttpException(
            HttpStatus.CONFLICT,"TRANSFER_CONFLICT","请通过经历模块确认资料处理方式",view(transfer));
        if(token!=null) opaqueToken(token);
    }
    private IntentView view(Intent intent) {
        Transfer transfer=intent.transferId()==null?null:store().transfer(intent.transferId(),false).orElse(null);
        Target target=store().target(intent.intentId(),intent.contextVersion()).orElseThrow();
        String targetState="RUNNING".equals(target.state())&&target.leaseUntil()!=null&&!target.leaseUntil().isAfter(now())?"RETRY_REQUIRED":target.state();
        String state=!intent.expiresAt().isAfter(now())?"EXPIRED":("GUEST".equals(intent.sourceKind())&&intent.userId()==null)?"WAITING_LOGIN":
            ("GUEST".equals(intent.sourceKind())&&(transfer==null||!"COMPLETED".equals(transfer.state())))?"WAITING_PROFILE":
            !"READY".equals(targetState)?"WAITING_TARGET":"READY";
        boolean ready="READY".equals(state);
        return new IntentView(intent.intentId(),state,intent.transferId(),transfer==null?null:transfer.state(),targetState,intent.contextVersion(),
            intent.expiresAt(),intent.routeName(),intent.action(),intent.draftId(),intent.draftRevision(),
            ready?target.resultTargetId():intent.targetId(),ready?target.resultRevision():intent.targetRevision(),ready?target.resultDisplayName():intent.targetDisplayName(),
            transfer==null?null:transfer.profileId(),transfer==null?null:transfer.profileRevision(),
            ready?new ReadyRoute("ResumeEditorPage",Map.of("intentId",intent.intentId())):null);
    }
    private TransferView view(Transfer transfer) {
        ConflictSummary conflict=transfer.conflictSections()==null?null:new ConflictSummary(Arrays.asList(transfer.conflictSections().split(",")),transfer.conflictCount());
        boolean retry=!"COMPLETED".equals(transfer.state())&&!"CANCELLED".equals(transfer.state())&&(transfer.leaseUntil()==null||!transfer.leaseUntil().isAfter(now()));
        String error=transfer.errorCode(); if(retry&&transfer.leaseUntil()!=null&&List.of("RUNNING","CHECKING").contains(transfer.state())) error="LEASE_EXPIRED";
        return new TransferView(transfer.transferId(),transfer.state(),transfer.inspectionState(),transfer.inspectionId(),transfer.inspectionExpiresAt(),conflict,
            "CONFLICT".equals(transfer.inspectionState())?List.of("OPEN_PROFILE_RESOLUTION","DEFER"):List.of("REINSPECT"),transfer.profileId(),transfer.profileRevision(),retry,transfer.attempts(),error);
    }
    private void fresh(Intent intent) { if(!intent.expiresAt().isAfter(now())) throw new ContinuationHttpException(HttpStatus.GONE,"FLOW_INTENT_EXPIRED","接续入口已过期，已保存资料仍保留",view(intent)); }
    private static void version(Intent intent,long version) { if(version<1||intent.contextVersion()!=version) throw new ContinuationHttpException(HttpStatus.CONFLICT,"REVISION_CONFLICT","岗位选择版本已变化",null); }
    public static String reference(String value,String field) {
        if(value==null||value.isBlank()||value.length()>128||value.chars().anyMatch(Character::isISOControl)) throw invalid(field,"引用须为非空且不超过128字符"); return value;
    }
    private static void opaqueToken(String value) { if(value.isBlank()||value.length()>512||value.chars().anyMatch(Character::isISOControl)) throw invalid("resolutionToken","处理凭据格式无效"); }
    private static void safeError(String code) { if(code!=null&&!code.matches("[A-Z][A-Z0-9_]{0,63}")) throw participantFailed(); }
    private static AccountException invalid(String field,String message) { return AccountException.invalidFields(Map.of(field,message)); }
    private static ContinuationHttpException dependency() { return new ContinuationHttpException(HttpStatus.SERVICE_UNAVAILABLE,"DEPENDENCY_NOT_READY","经历或岗位模块尚未接入接续接口",null); }
    private static ContinuationHttpException participantFailed() { return new ContinuationHttpException(HttpStatus.SERVICE_UNAVAILABLE,"PARTICIPANT_FAILED","接续暂未完成，请稍后重试",null); }
    private static ContinuationHttpException safeFailure(RuntimeException failure) {
        if(failure instanceof ContinuationHttpException safe&&List.of("PARTICIPANT_TIMEOUT","PARTICIPANT_BUSY").contains(safe.code())) return safe;
        return participantFailed();
    }
    private static ContinuationHttpException busy() { return new ContinuationHttpException(HttpStatus.CONFLICT,"TASK_STATE_CHANGED","任务仍在处理或租约已变化，请读取最新状态",null); }
    private static ContinuationHttpException notFound() { return new ContinuationHttpException(HttpStatus.NOT_FOUND,"RESOURCE_NOT_FOUND","资源不存在或不属于当前身份",null); }
}
