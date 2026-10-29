package com.jobassistant.modules.resume.service;

import com.jobassistant.modules.account.api.AccountApi;
import com.jobassistant.modules.account.api.orchestration.AccountWriteGuard;
import com.jobassistant.modules.resume.api.v1.*;
import com.jobassistant.modules.resume.api.v1.GenerationModels.*;
import com.jobassistant.modules.resume.api.v1.WorkspaceModels.MutationReceipt;
import com.jobassistant.modules.resume.domain.ResumeRows.*;
import com.jobassistant.modules.resume.repository.*;
import com.jobassistant.modules.resume.repository.GenerationRepository.Row;
import com.jobassistant.modules.resume.service.generation.GenerationPipeline;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.*;

/** First generation only: trusted inputs, validated content, guarded atomic save, separate PDF status. */
@Service
@Profile("mysql")
public class ResumeGenerationService {
    private final ResumeRepository resumes;
    private final GenerationRepository jobs;
    private final AccountApi accounts;
    private final AccountWriteGuard guard;
    private final GenerationPipeline pipeline;
    private final PdfExportService pdf;
    private final TransactionTemplate writes, failures;
    private final Clock clock;
    private final String token=UUID.randomUUID().toString();
    private final ConcurrentMap<String,Work> work=new ConcurrentHashMap<>();
    private final Semaphore capacity=new Semaphore(6);
    private final ThreadPoolExecutor executor=new ThreadPoolExecutor(2,2,0,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<>(4),
        r->{var t=new Thread(r,"resume-generation");t.setDaemon(true);return t;},new ThreadPoolExecutor.AbortPolicy());
    private final ScheduledExecutorService deadlines=Executors.newSingleThreadScheduledExecutor(r->{var t=new Thread(r,"resume-generation-timeout");t.setDaemon(true);return t;});
    // Deadline callbacks never wait on account/document locks. At most six admitted jobs can expire.
    private final ThreadPoolExecutor failureWrites=new ThreadPoolExecutor(2,2,0,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<>(6),
        r->{var t=new Thread(r,"resume-generation-failure");t.setDaemon(true);return t;},new ThreadPoolExecutor.AbortPolicy());
    @Value("${resume.generation.total-timeout-seconds:90}") private long timeoutSeconds=90;
    private volatile boolean available,closed;
    public ResumeGenerationService(ResumeRepository resumes,GenerationRepository jobs,AccountApi accounts,
            AccountWriteGuard guard,GenerationPipeline pipeline,PdfExportService pdf,PlatformTransactionManager manager,Clock clock){
        this.resumes=resumes;this.jobs=jobs;this.accounts=accounts;this.guard=guard;this.pipeline=pipeline;this.pdf=pdf;this.clock=clock;
        writes=new TransactionTemplate(manager);failures=new TransactionTemplate(manager);
        failures.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }
    @PostConstruct public synchronized void start(){
        if(timeoutSeconds<1||timeoutSeconds>120)throw new IllegalArgumentException("Generation timeout must be 1..120 seconds");
        if(closed||(available&&jobs.ownsCoordinator()))return;
        available=false;if(!work.isEmpty())return;
        jobs.releaseCoordinator();if(jobs.acquireCoordinator()){jobs.recoverInterrupted(now());available=true;}
    }
    private Instant now(){return clock.instant().truncatedTo(ChronoUnit.MICROS);}
    private static String id(String v){if(v==null||!v.matches("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}"))throw new IllegalArgumentException("Invalid identifier");return v;}
    private static ResumeException unavailable(String code){return new ResumeException(503,code,"生成服务暂不可用，已有简历不受影响，请稍后重试");}
    private DocumentRow owned(String resume,boolean lock){
        var d=(lock?resumes.lockDocument(id(resume)):resumes.findDocument(id(resume))).orElseThrow(ResumeException::missing);
        accounts.requireOwner("USER",d.owner());if(!"ACTIVE".equals(d.state()))throw ResumeException.missing();return d;
    }
    private DocumentRow workerDocument(Row row){
        var d=resumes.lockDocument(row.resumeId()).orElseThrow(ResumeException::missing);
        if(!d.owner().equals(row.owner())||!"ACTIVE".equals(d.state()))throw ResumeException.missing();return d;
    }
    private static void empty(DocumentRow d){if(d.currentVersion()!=null||d.currentRevision()!=null)throw new ResumeException(409,"GENERATION_REQUIRES_EMPTY_RESUME","已有保存内容，请新建空简历再生成；已有内容的 AI 修改须走候选确认流程");}
    private void idle(String resumeId){if(jobs.hasActive(resumeId))throw new ResumeException(409,"GENERATION_IN_PROGRESS","此草稿已有生成任务，请等待当前任务结束");}
    private Row ownedJob(String resume,String task){
        var d=owned(resume,false);var row=jobs.find(id(task),false).orElseThrow(ResumeException::missing);
        if(!row.owner().equals(d.owner())||!row.resumeId().equals(d.id()))throw ResumeException.missing();return row;
    }
    private Row existing(String owner,String resume,Request request,String hash){
        var operation=resumes.findOperation(owner,request.operationId());
        if(operation.isEmpty())return null;
        if(!"GENERATE".equals(operation.get().kind())||!hash.equals(operation.get().requestHash()))
            throw new ResumeException(409,"IDEMPOTENCY_CONFLICT","操作标识已用于不同请求");
        var receipt=ContractJson.read(operation.get().receiptJson(),MutationReceipt.class);
        var result=jobs.find(receipt.taskId(),true).orElseThrow(ResumeException::missing);
        if(!result.owner().equals(owner)||!result.resumeId().equals(resume))throw ResumeException.missing();return result;
    }
    public GenerationPipeline.Capabilities capabilities(){accounts.currentUser();return pipeline.capabilities();}
    public View request(String resumeId,Request request){
        String owner=id(accounts.currentUser().userId());id(resumeId);
        String hash=ContractDigests.sha256(Map.of("resumeId",resumeId,"request",request));
        Row previous=writes.execute(s->{guard.requireActiveUserForWrite(owner);var d=owned(resumeId,true);
            Row found=existing(owner,resumeId,request,hash);if(found==null){empty(d);idle(resumeId);}return found;});
        if(previous!=null)return get(resumeId,previous.taskId());
        if(!pipeline.capabilities().ready())throw unavailable("GENERATION_DEPENDENCY_NOT_READY");
        // B/C authorization runs on the request thread; no browser principal is copied into worker threads.
        InputBasis basis=pipeline.capture(owner,request.targetId());
        if(!request.targetId().equals(basis.target().targetId()))throw new ResumeException(409,"INPUT_BASIS_MISMATCH","目标快照与请求不一致");
        if(ContractJson.write(basis).getBytes(java.nio.charset.StandardCharsets.UTF_8).length>512*1024)throw new ResumeException(413,"REQUEST_TOO_LARGE","生成依据过大，请精简后重试");
        start();
        Row row=writes.execute(s->{
            guard.requireActiveUserForWrite(owner);var d=owned(resumeId,true);Row found=existing(owner,resumeId,request,hash);
            if(found!=null)return found;empty(d);idle(resumeId);
            if(!available||!jobs.ownsCoordinator())throw unavailable("WORKER_UNAVAILABLE");
            if(!capacity.tryAcquire())throw unavailable("BUSY");
            Instant time=now();String task=UUID.randomUUID().toString();
            var next=new Row(task,owner,resumeId,request.targetId(),ContractJson.write(basis),null,"QUEUED",null,null,null,null,token,time,time);
            var job=new Work(next,basis);work.put(task,job);
            try{
                jobs.insert(next);
                var receipt=new MutationReceipt(request.operationId(),"GENERATE",resumeId,null,null,task,time);
                resumes.insertOperation(new OperationRow(owner,request.operationId(),"GENERATE",hash,ContractJson.write(receipt),time));
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization(){
                    @Override public void afterCommit(){try{job.submit();}catch(RejectedExecutionException stopped){fail(next,"WORKER_INTERRUPTED");job.finished();}}
                    @Override public void afterCompletion(int status){if(status!=STATUS_COMMITTED)job.finished();}
                });return next;
            }catch(RuntimeException error){job.finished();throw error;}
        });
        return view(row,null);
    }
    public View get(String resumeId,String taskId){
        accounts.currentUser();Row row=ownedJob(resumeId,taskId);start();
        if(Set.of("QUEUED","GENERATING","VALIDATING","PDF_PENDING").contains(row.status())&&row.exportId()==null
                &&token.equals(row.token())&&!work.containsKey(row.taskId())&&available&&jobs.ownsCoordinator()){
            fail(row,"WORKER_INTERRUPTED");row=ownedJob(resumeId,taskId);
        }else row=ownedJob(resumeId,taskId); // startup recovery may have changed a prior worker's row
        ExportModels.ExportView export=null;
        if(row.exportId()!=null){
            export=pdf.getForGeneration(row.owner(),row.resumeId(),row.exportId());
            String next=switch(export.status()){case "SUCCEEDED"->"SUCCEEDED";case "FAILED","CANCELLED"->"SAVED_PDF_FAILED";default->"PDF_PENDING";};
            if(!row.status().equals(next)||!Objects.equals(row.errorCode(),export.errorCode())){
                final Row observed=row;final var output=export;
                row=writes.execute(s->{guard.requireActiveUserForWrite(observed.owner());workerDocument(observed);
                    Row current=jobs.find(observed.taskId(),true).orElseThrow(ResumeException::missing);
                    if(Set.of("SUCCEEDED","SAVED_PDF_FAILED").contains(current.status()))return current;
                    var updated=change(current,next,output.errorCode(),current.validationJson(),current.versionId(),current.revision(),current.exportId());jobs.update(updated);return updated;});
            }
        }
        return view(row,export);
    }
    private View view(Row row,ExportModels.ExportView export){
        String pdfStatus=row.status().equals("SUCCEEDED")?"SUCCEEDED":row.status().equals("SAVED_PDF_FAILED")?(export!=null&&export.status().equals("CANCELLED")?"CANCELLED":"FAILED"):export!=null?export.status():row.versionId()==null?"NOT_REQUESTED":row.status().equals("SAVED_PDF_FAILED")?"FAILED":"QUEUED";
        return new View(row.taskId(),row.resumeId(),row.targetId(),row.status(),row.versionId()==null?"NOT_SAVED":"SAVED",pdfStatus,row.errorCode(),row.versionId(),row.revision(),row.exportId(),row.createdAt(),row.updatedAt());
    }
    private Row change(Row row,String state,String error,String evidence,String version,String revision,String export){
        return new Row(row.taskId(),row.owner(),row.resumeId(),row.targetId(),row.basisJson(),evidence,state,error,version,revision,export,row.token(),row.createdAt(),now());
    }
    private void fail(Row observed,String error){
        try{failures.executeWithoutResult(s->{guard.requireActiveUserForWrite(observed.owner());workerDocument(observed);
            var value=jobs.find(observed.taskId(),true);if(value.isEmpty())return;var r=value.get();
            if(!token.equals(r.token())||!Set.of("QUEUED","GENERATING","VALIDATING","PDF_PENDING").contains(r.status())||r.exportId()!=null)return;
            jobs.update(change(r,r.versionId()==null?"FAILED":"SAVED_PDF_FAILED",error,r.validationJson(),r.versionId(),r.revision(),null));
        });}catch(RuntimeException unavailableOrDeleted){ /* Restart/get recovery can finish an orphan; deletion wins. */ }
    }
    private void validate(GenerationPipeline.Result result,InputBasis basis){
        if(result==null||result.document()==null||result.validation()==null)throw unavailable("VALIDATION_INVALID");
        var d=result.document();var v=result.validation();basis.validateReferences(d);
        if(v.result()!=CandidateEnvelope.ValidationResult.PASSED||!v.contentSha256().equals(ContractDigests.sha256(d))
                ||!v.profileSha256().equals(ContractDigests.sha256(basis.profile()))||!v.targetSha256().equals(ContractDigests.sha256(basis.target()))
                ||v.checkedAt().isAfter(now().plusSeconds(60))||v.checkedAt().isBefore(now().minusSeconds(300))
                ||d.photo()!=null||d.sections().stream().flatMap(x->x.entries().stream()).flatMap(x->x.bullets().stream())
                    .anyMatch(x->x.verification()!=ResumeDocument.Verification.CONFIRMED||x.factIds().isEmpty()))
            throw unavailable("VALIDATION_INVALID");
    }
    private final class Work implements Runnable{
        final Row original;final InputBasis basis;final AtomicBoolean released=new AtomicBoolean();
        volatile Thread thread;volatile boolean cancelled,timedOut;volatile ScheduledFuture<?> timeout;
        Work(Row original,InputBasis basis){this.original=original;this.basis=basis;}
        synchronized void finished(){if(released.compareAndSet(false,true)){var deadline=timeout;if(deadline!=null)deadline.cancel(false);work.remove(original.taskId(),this);capacity.release();}}
        // Submission and expiry share one small lifecycle lock: expiry cannot miss a task
        // between arming its timer and actually entering the executor queue.
        synchronized void submit(){timeout=deadlines.schedule(this::expire,timeoutSeconds,TimeUnit.SECONDS);executor.execute(this);}
        void expire(){
            final boolean removed;
            synchronized(this){
                if(released.get()||cancelled)return;
                timedOut=true;Thread active=thread;if(active!=null)active.interrupt();
                removed=active==null&&executor.remove(this);
            }
            try{failureWrites.execute(()->{try{fail(original,"GENERATION_TIMEOUT");}finally{if(removed)finished();}});}
            catch(RejectedExecutionException shutdown){if(removed)finished();}
        }
        synchronized void cancel(){cancelled=true;if(thread!=null)thread.interrupt();else if(executor.remove(this))finished();}
        void check(){if(cancelled||timedOut||Thread.currentThread().isInterrupted())throw unavailable(timedOut?"GENERATION_TIMEOUT":"WORKER_INTERRUPTED");if(!available||!jobs.ownsCoordinator())throw unavailable("WORKER_INTERRUPTED");}
        void phase(String status){check();writes.executeWithoutResult(s->{guard.requireActiveUserForWrite(original.owner());var d=workerDocument(original);empty(d);
            var r=jobs.find(original.taskId(),true).orElseThrow(ResumeException::missing);if(!Set.of("QUEUED","GENERATING").contains(r.status()))throw ResumeException.state();
            jobs.update(change(r,status,null,null,null,null,null));check();});check();}
        public void run(){
            synchronized(this){thread=Thread.currentThread();}
            try{
                check();
                phase("GENERATING");var result=pipeline.generate(basis,()->phase("VALIDATING"));check();validate(result,basis);
                Row saved=writes.execute(s->{check();guard.requireActiveUserForWrite(original.owner());var d=workerDocument(original);empty(d);
                    var r=jobs.find(original.taskId(),true).orElseThrow(ResumeException::missing);
                    if(!Set.of("GENERATING","VALIDATING").contains(r.status())||!token.equals(r.token()))throw ResumeException.state();
                    String version=UUID.randomUUID().toString(),revision=UUID.randomUUID().toString();Instant time=now();
                    new SavedResumeRevision(r.owner(),r.resumeId(),version,revision,result.document(),basis);
                    resumes.insertVersion(new VersionRow(version,r.resumeId(),"AI_GENERATED",null,revision,time));
                    resumes.insertRevision(new RevisionRow(revision,version,ContractJson.write(result.document()),r.basisJson(),ContractDigests.sha256(result.document()),time));
                    resumes.updateVersionHead(version,revision);
                    resumes.updateDocument(new DocumentRow(d.id(),d.owner(),d.title(),"ACTIVE",version,revision,d.createdAt(),time));
                    var updated=change(r,"PDF_PENDING",null,ContractJson.write(result.validation()),version,revision,null);jobs.update(updated);check();return updated;
                });
                check();var export=pdf.requestForGeneration(saved.owner(),saved.resumeId(),saved.versionId(),saved.revision());check();
                writes.executeWithoutResult(s->{guard.requireActiveUserForWrite(saved.owner());workerDocument(saved);
                    var current=jobs.find(saved.taskId(),true).orElseThrow(ResumeException::missing);
                    if(!"PDF_PENDING".equals(current.status()))return;
                    jobs.update(change(current,"PDF_PENDING",null,current.validationJson(),current.versionId(),current.revision(),export.exportId()));});
            }catch(RuntimeException error){if(!cancelled)fail(original,timedOut?"GENERATION_TIMEOUT":error instanceof ResumeException r?r.code():"GENERATION_FAILED");}
            finally{synchronized(this){thread=null;finished();}}
        }
    }
    private boolean cancel(Predicate<Work> selected){work.values().stream().filter(selected).forEach(Work::cancel);return work.values().stream().noneMatch(selected);}
    public boolean cancelResume(String id){return cancel(w->w.original.resumeId().equals(id));}
    public boolean cancelOwner(String owner){return cancel(w->w.original.owner().equals(owner));}
    @PreDestroy public void close(){closed=true;available=false;cancel(w->true);executor.shutdownNow();deadlines.shutdownNow();failureWrites.shutdown();
        try{boolean workersStopped=executor.awaitTermination(5,TimeUnit.SECONDS);boolean failuresStopped=failureWrites.awaitTermination(5,TimeUnit.SECONDS);if(workersStopped&&failuresStopped)jobs.releaseCoordinator();}catch(InterruptedException interrupted){Thread.currentThread().interrupt();}}
}
