package com.jobassistant.modules.resume.service.ai;

import com.jobassistant.modules.account.api.AccountApi;
import com.jobassistant.modules.account.api.orchestration.AccountWriteGuard;
import com.jobassistant.modules.resume.api.v1.*;
import com.jobassistant.modules.resume.api.v1.AiCollaborationModels.*;
import com.jobassistant.modules.resume.api.v1.WorkspaceModels.*;
import com.jobassistant.modules.resume.domain.ResumeRows.*;
import com.jobassistant.modules.resume.repository.*;
import com.jobassistant.modules.resume.repository.ResumeAiRepository.*;
import com.jobassistant.modules.resume.service.*;
import jakarta.annotation.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service @Profile("mysql")
public class ResumeAiCollaborationService {
    private final ResumeRepository resumes;private final ResumeAiRepository ai;private final MysqlResumeService workspace;
    private final AccountApi accounts;private final AccountWriteGuard guard;private final ObjectProvider<ResumeAiProvider> providers;
    private final TransactionTemplate writes;private final Clock clock;private final AiCallGate calls=new AiCallGate();
    private final Set<String> inFlight=ConcurrentHashMap.newKeySet();
    private final ScheduledExecutorService notifications=Executors.newSingleThreadScheduledExecutor(r->{var t=new Thread(r,"resume-ai-notifications");t.setDaemon(true);return t;});
    // Only the single notification scheduler advances this cursor. A restart safely rescans stable event IDs.
    private String notificationCursor;
    @Value("${resume.ai.timeout-seconds:15}") private long timeoutSeconds=15;
    public ResumeAiCollaborationService(ResumeRepository resumes,ResumeAiRepository ai,MysqlResumeService workspace,AccountApi accounts,
            AccountWriteGuard guard,ObjectProvider<ResumeAiProvider> providers,PlatformTransactionManager manager,Clock clock){
        this.resumes=resumes;this.ai=ai;this.workspace=workspace;this.accounts=accounts;this.guard=guard;this.providers=providers;this.clock=clock;writes=new TransactionTemplate(manager);
    }
    @PostConstruct public void start(){if(timeoutSeconds<1||timeoutSeconds>60)throw new IllegalArgumentException("Invalid AI timeout");notifications.scheduleWithFixedDelay(this::deliverPending,10,10,TimeUnit.SECONDS);}
    @PreDestroy public void close(){notifications.shutdownNow();calls.close();}
    public boolean cancelOwner(String owner){return calls.cancelOwner(owner);}
    public boolean cancelResume(String resume){return calls.cancelResume(resume);}
    private Instant now(){return clock.instant().truncatedTo(java.time.temporal.ChronoUnit.MICROS);}
    private static String id(String id){if(id==null||!id.matches("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}"))throw new IllegalArgumentException("Invalid ID");return id;}
    private DocumentRow owned(String resume,boolean lock){var d=(lock?resumes.lockDocument(id(resume)):resumes.findDocument(id(resume))).orElseThrow(ResumeException::missing);accounts.requireOwner("USER",d.owner());if(!d.state().equals("ACTIVE"))throw ResumeException.missing();return d;}
    private DocumentRow worker(String owner,String resume){var d=resumes.lockDocument(resume).orElseThrow(ResumeException::missing);if(!d.owner().equals(owner)||!d.state().equals("ACTIVE"))throw ResumeException.missing();return d;}
    private RequestRow ownedRequest(String resume,String task,String kind){var d=owned(resume,false);var r=ai.request(id(task),false).orElseThrow(ResumeException::missing);if(!r.owner().equals(d.owner())||!r.resumeId().equals(resume)||!r.kind().equals(kind))throw ResumeException.missing();return r;}
    private static Context context(RequestRow r){return ContractJson.read(r.contextJson(),Context.class);}
    private static boolean current(DocumentRow d,Context c){return Objects.equals(d.currentVersion(),c.binding().versionId())&&Objects.equals(d.currentRevision(),c.binding().revision());}
    private ResumeAiProvider availableProvider(){try{return providers.getIfAvailable();}catch(RuntimeException unavailable){return null;}}
    private boolean ready(ResumeAiProvider p,String kind){try{return p!=null&&(kind.equals("CANDIDATE")?p.candidatesReady():kind.equals("SCORE")?p.scoresReady():p.notificationsReady());}catch(RuntimeException unavailable){return false;}}
    private ResumeAiProvider provider(String kind){var p=availableProvider();if(!ready(p,kind))throw AiCallGate.failure("AI_DEPENDENCY_NOT_READY");return p;}
    public Capabilities capabilities(){accounts.currentUser();var p=availableProvider();boolean candidate=ready(p,"CANDIDATE"),score=ready(p,"SCORE"),notify=ready(p,"NOTIFICATION");
        return new Capabilities(candidate,score,notify,false,candidate&&score&&notify?List.of():List.of("E 尚未发布兼容完整简历、校验摘要与保存回执的 v1 协作接口"));}
    private String register(String resume,String kind,String operation,String version,String revision,String instruction,Object command){
        String owner=accounts.currentUser().userId();String hash=ContractDigests.sha256(Map.of("resumeId",resume,"request",command));
        String existing=writes.execute(s->{guard.requireActiveUserForWrite(owner);owned(resume,true);return prior(owner,operation,kind,hash);});if(existing!=null)return existing;
        provider(kind);var saved=workspace.revision(resume,version,revision);
        if(saved.basis()==null)throw new ResumeException(409,"INPUT_BASIS_REQUIRED","缺少已确认事实与岗位依据，请先完成首次生成");
        if(kind.equals("CANDIDATE")&&saved.document().sections().stream().flatMap(x->x.entries().stream()).flatMap(x->x.bullets().stream()).anyMatch(x->x.verification()!=ResumeDocument.Verification.CONFIRMED))
            throw new ResumeException(409,"UNVERIFIED_MANUAL_CONTENT","存在手工未确认内容，请先在经历库确认事实；评分不代表事实校验");
        var frozen=new Context(saved,Binding.of(saved));String json=ContractJson.write(frozen);if(json.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>512*1024)throw new IllegalArgumentException("Context too large");
        return writes.execute(s->{guard.requireActiveUserForWrite(owner);var d=owned(resume,true);String old=prior(owner,operation,kind,hash);if(old!=null)return old;
            if(!current(d,frozen))throw ResumeException.conflict();String task=UUID.randomUUID().toString();Instant time=now();
            resumes.insertTask(new TaskRow(task,owner,resume,kind,version,revision,"PENDING",null,time,time));
            ai.insert(new RequestRow(task,owner,resume,kind,json,instruction,"PENDING","[]",null,null,time,time));
            var receipt=new MutationReceipt(operation,"AI_"+kind,resume,version,revision,task,time);
            resumes.insertOperation(new OperationRow(owner,operation,"AI_"+kind,hash,ContractJson.write(receipt),time));return task;});
    }
    private String prior(String owner,String operation,String kind,String hash){var prior=resumes.findOperation(owner,operation);if(prior.isEmpty())return null;
        if(!prior.get().kind().equals("AI_"+kind)||!prior.get().requestHash().equals(hash))throw new ResumeException(409,"IDEMPOTENCY_CONFLICT","操作标识已用于其他请求");
        return ContractJson.read(prior.get().receiptJson(),MutationReceipt.class).taskId();}
    public CandidateView requestCandidate(String resume,CandidateRequest command){return candidate(resume,register(resume,"CANDIDATE",command.operationId(),command.expectedVersionId(),command.expectedRevision(),command.message(),command));}
    public ScoreView requestScore(String resume,ScoreRequest command){return score(resume,register(resume,"SCORE",command.operationId(),command.expectedVersionId(),command.expectedRevision(),null,command));}
    public CandidateView candidate(String resume,String task){
        RequestRow r=ownedRequest(resume,task,"CANDIDATE");var t=resumes.findTask(task).orElseThrow(ResumeException::missing);var c=context(r);var d=owned(resume,false);
        if(r.state().equals("PENDING")&&t.state().equals("PENDING")&&current(d,c)&&inFlight.add(task)){
            var remaining=new java.util.concurrent.atomic.AtomicInteger(2);Runnable release=()->{if(remaining.decrementAndGet()==0)inFlight.remove(task);};
            boolean submitted=false;try{var p=provider("CANDIDATE");String instruction=r.instruction();submitted=true;var reply=calls.call(c.binding().ownerUserId(),resume,()->p.candidate(task,c,instruction),timeoutSeconds,release);acceptCandidate(r,reply);}
            catch(RuntimeException failure){recordFailure(r,failure);}finally{if(!submitted)release.run();release.run();}
        }
        r=ownedRequest(resume,task,"CANDIDATE");t=resumes.findTask(task).orElseThrow(ResumeException::missing);d=owned(resume,false);
        CandidateEnvelope envelope=t.payloadJson()==null?null:ContractJson.read(t.payloadJson(),CandidateEnvelope.class);
        String state=t.state();boolean latest=current(d,context(r));
        if(!Set.of("CONFIRMED","ABANDONED","CANCELLED").contains(state)){
            state=r.state();if(!latest)state="STALE";else if(envelope!=null&&!envelope.expiresAt().isAfter(now()))state="EXPIRED";
        }
        return new CandidateView(task,resume,state,t.baseVersion(),t.baseRevision(),latest,envelope==null?null:envelope.candidateDocument(),envelope==null?null:envelope.contentSha256(),
            List.of(ContractJson.read(r.changesJson(),String[].class)),envelope==null?List.of():envelope.conflicts(),envelope==null?null:envelope.expiresAt(),r.errorCode());
    }
    private void acceptCandidate(RequestRow observed,CandidateReply reply){
        if(reply==null)throw AiCallGate.failure("AI_INVALID_RESPONSE");
        var context=context(observed);var envelope=reply.candidate();
        if(Set.of("READY","BLOCKED").contains(reply.state())){
            var b=context.binding();
            if(!envelope.taskId().equals(observed.taskId())||!envelope.ownerUserId().equals(b.ownerUserId())||!envelope.resumeId().equals(b.resumeId())
                ||!envelope.baseVersionId().equals(b.versionId())||!envelope.baseRevision().equals(b.revision())||!envelope.basis().equals(context.saved().basis())
                ||!Objects.equals(envelope.candidateDocument().photo(),context.saved().document().photo())
                ||!envelope.status().name().equals(reply.state())||!envelope.expiresAt().isAfter(now())||envelope.validation().checkedAt().isAfter(now())
                ||envelope.validation().checkedAt().isBefore(now().minusSeconds(300)))throw AiCallGate.failure("AI_INVALID_RESPONSE");
        }
        writes.executeWithoutResult(s->{guard.requireActiveUserForWrite(observed.owner());var d=worker(observed.owner(),observed.resumeId());var row=ai.request(observed.taskId(),true).orElseThrow(ResumeException::missing);
            var task=resumes.lockTask(observed.taskId()).orElseThrow(ResumeException::missing);if(!row.state().equals("PENDING")||!task.state().equals("PENDING"))return;
            if(!current(d,context)){stale(row,task);return;}
            if(Set.of("READY","BLOCKED").contains(reply.state()))workspace.publishCandidate(envelope);
            else if(reply.state().equals("FAILED"))resumes.updateTask(new TaskRow(task.id(),task.owner(),task.resumeId(),task.kind(),task.baseVersion(),task.baseRevision(),"FAILED",null,task.createdAt(),now()));
            ai.update(row.taskId(),reply.state(),ContractJson.write(reply.changes()),null,reply.state().equals("FAILED")?"AI_PROVIDER_FAILED":null,now());});
    }
    public ScoreView score(String resume,String task){
        RequestRow observed=ownedRequest(resume,task,"SCORE");var frozen=context(observed);
        if(observed.state().equals("PENDING")&&current(owned(resume,false),frozen)&&inFlight.add(task)){
            var remaining=new java.util.concurrent.atomic.AtomicInteger(2);Runnable release=()->{if(remaining.decrementAndGet()==0)inFlight.remove(task);};
            boolean submitted=false;try{var p=provider("SCORE");submitted=true;var reply=calls.call(frozen.binding().ownerUserId(),resume,()->p.score(task,frozen),timeoutSeconds,release);acceptScore(observed,reply);}
            catch(RuntimeException failure){recordFailure(observed,failure);}finally{if(!submitted)release.run();release.run();}
        }
        var row=ownedRequest(resume,task,"SCORE");var report=row.reportJson()==null?null:ContractJson.read(row.reportJson(),ScoreReport.class);boolean latest=current(owned(resume,false),context(row));
        String state=!latest?"STALE":report!=null&&!report.expiresAt().isAfter(now())?"EXPIRED":row.state();return new ScoreView(task,resume,state,latest,report,row.errorCode());
    }
    private void acceptScore(RequestRow observed,ScoreReply reply){
        if(reply==null)throw AiCallGate.failure("AI_INVALID_RESPONSE");var frozen=context(observed);
        if(reply.state().equals("READY")&&(!reply.report().binding().equals(frozen.binding())||reply.report().createdAt().isAfter(now())||!reply.report().expiresAt().isAfter(now())))throw AiCallGate.failure("AI_INVALID_RESPONSE");
        String json=reply.report()==null?null:ContractJson.write(reply.report());if(json!=null&&json.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>128*1024)throw AiCallGate.failure("AI_INVALID_RESPONSE");
        writes.executeWithoutResult(s->{guard.requireActiveUserForWrite(observed.owner());var d=worker(observed.owner(),observed.resumeId());var row=ai.request(observed.taskId(),true).orElseThrow(ResumeException::missing);var task=resumes.lockTask(row.taskId()).orElseThrow(ResumeException::missing);
            if(!row.state().equals("PENDING")||!task.state().equals("PENDING"))return;if(!current(d,frozen)){stale(row,task);return;}
            ai.update(row.taskId(),reply.state(),"[]",json,reply.state().equals("FAILED")?"AI_PROVIDER_FAILED":null,now());
            resumes.updateTask(new TaskRow(task.id(),task.owner(),task.resumeId(),task.kind(),task.baseVersion(),task.baseRevision(),reply.state(),null,task.createdAt(),now()));});
    }
    private void stale(RequestRow row,TaskRow task){ai.update(row.taskId(),"STALE",row.changesJson(),row.reportJson(),"REVISION_CONFLICT",now());resumes.updateTask(new TaskRow(task.id(),task.owner(),task.resumeId(),task.kind(),task.baseVersion(),task.baseRevision(),"STALE",null,task.createdAt(),now()));}
    private void recordFailure(RequestRow observed,RuntimeException failure){
        String reported=failure instanceof ResumeException known?known.code():"AI_INVALID_RESPONSE";
        String code=Set.of("AI_BUSY","AI_TIMEOUT","AI_INTERRUPTED","AI_DEPENDENCY_NOT_READY","AI_INVALID_RESPONSE","REVISION_CONFLICT").contains(reported)?reported:"AI_UNAVAILABLE";
        try{writes.executeWithoutResult(s->{guard.requireActiveUserForWrite(observed.owner());var d=worker(observed.owner(),observed.resumeId());var row=ai.request(observed.taskId(),true).orElseThrow(ResumeException::missing);var task=resumes.lockTask(row.taskId()).orElseThrow(ResumeException::missing);
            if(!row.state().equals("PENDING")||!task.state().equals("PENDING"))return;if(!current(d,context(row))){stale(row,task);return;}
            ai.update(row.taskId(),"FAILED",row.changesJson(),null,code,now());resumes.updateTask(new TaskRow(task.id(),task.owner(),task.resumeId(),task.kind(),task.baseVersion(),task.baseRevision(),"FAILED",null,task.createdAt(),now()));});}
        catch(RuntimeException deletedOrUnavailable){/* Deletion/freeze wins. Pending requests may safely retry their idempotent E task. */}
    }
    public NotificationView notification(String resume,String task){owned(resume,false);var event=ai.event(id(task),false).orElseThrow(ResumeException::missing);if(!event.resumeId().equals(resume))throw ResumeException.missing();return notification(event);}
    private NotificationView notification(OutboxRow event){return new NotificationView(event.eventId(),event.taskId(),event.state(),event.attempts(),event.errorCode());}
    public NotificationView retryNotification(String resume,String task){notification(resume,task);deliver(ai.event(task,false).orElseThrow());return notification(resume,task);}
    private void deliverPending(){
        try{
            var p=availableProvider();if(!ready(p,"NOTIFICATION"))return;
            var pending=ai.pendingAfter(notificationCursor);
            if(pending.isEmpty()&&notificationCursor!=null){notificationCursor=null;pending=ai.pendingAfter(null);}
            for(var event:pending){
                // Advance even when A's guard rejects this owner before an attempt can be recorded.
                notificationCursor=event.eventId();
                try{deliver(event);}catch(RuntimeException retryLater){ }
            }
        }catch(RuntimeException retryLater){ }
    }
    private void deliver(OutboxRow event){
        if(event.state().equals("SENT"))return;var provider=provider("NOTIFICATION");
        Boolean pending=writes.execute(s->{guard.requireActiveUserForWrite(event.owner());worker(event.owner(),event.resumeId());var current=ai.event(event.taskId(),true).orElseThrow(ResumeException::missing);if(current.state().equals("SENT"))return false;ai.attempt(event.taskId(),now());return true;});if(!Boolean.TRUE.equals(pending))return;
        String error=null;try{calls.call(event.owner(),event.resumeId(),()->{provider.saved(event.eventId(),event.owner(),ContractJson.read(event.receiptJson(),CandidateEnvelope.SaveReceipt.class));return true;},timeoutSeconds);}catch(RuntimeException failed){error="AI_NOTIFICATION_FAILED";}
        final String result=error;writes.executeWithoutResult(s->{guard.requireActiveUserForWrite(event.owner());worker(event.owner(),event.resumeId());ai.delivered(event.taskId(),result,now());});
    }
}
