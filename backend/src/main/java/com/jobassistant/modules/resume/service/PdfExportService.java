package com.jobassistant.modules.resume.service;

import com.jobassistant.modules.account.api.AccountApi;
import com.jobassistant.modules.account.api.orchestration.AccountWriteGuard;
import com.jobassistant.modules.resume.api.v1.*;
import com.jobassistant.modules.resume.api.v1.ExportModels.*;
import com.jobassistant.modules.resume.domain.ResumeRows.*;
import com.jobassistant.modules.resume.repository.*;
import com.jobassistant.modules.resume.repository.ResumeExportRepository.ExportRow;
import com.jobassistant.modules.resume.service.render.*;
import com.jobassistant.modules.resume.service.render.ResumePdfRenderer.*;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.security.MessageDigest;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.*;

/** Immutable snapshots and private DB artifacts; compiler calls never hold a database transaction. */
@Service
@Profile("mysql")
public class PdfExportService implements ResumeExportApi {
    public record RenderSnapshot(String ownerUserId,String resumeId,String versionId,String revision,String scope,
            String candidateTaskId,ResumeDocument document,InputBasis basis,RenderIdentity identity) { }
    private final ResumeExportRepository exports;
    private final ResumeRepository resumes;
    private final AccountApi accounts;
    private final AccountWriteGuard guard;
    private final ResumePdfRenderer renderer;
    private final TransactionTemplate writes,reads,failures;
    private final Clock clock;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private ResumePhotoRepository photos;
    private final String token=UUID.randomUUID().toString();
    private final Semaphore capacity=new Semaphore(6);
    private final ConcurrentMap<String,Work> work=new ConcurrentHashMap<>();
    private final ThreadPoolExecutor executor=new ThreadPoolExecutor(2,2,0L,TimeUnit.MILLISECONDS,
        new ArrayBlockingQueue<>(4),r->{var t=new Thread(r,"resume-pdf-worker");t.setDaemon(true);return t;},new ThreadPoolExecutor.AbortPolicy());
    private volatile boolean available;
    private volatile boolean closed;
    public PdfExportService(ResumeExportRepository exports,ResumeRepository resumes,AccountApi accounts,
            AccountWriteGuard guard,ResumePdfRenderer renderer,PlatformTransactionManager manager,Clock clock) {
        this.exports=exports;this.resumes=resumes;this.accounts=accounts;this.guard=guard;this.renderer=renderer;this.clock=clock;
        this.writes=new TransactionTemplate(manager);this.reads=new TransactionTemplate(manager);this.reads.setReadOnly(true);
        this.failures=new TransactionTemplate(manager);
        this.failures.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }
    @PostConstruct public synchronized void start() {
        if (closed || (available && exports.ownsCoordinator())) return;
        available=false;
        // A lost connection must not cause this instance to recover another live coordinator's jobs.
        if (!work.isEmpty()) return;
        exports.releaseCoordinator();
        if (exports.acquireCoordinator()) { exports.recoverInterrupted(now()); available=true; }
    }
    private Instant now() { return clock.instant().truncatedTo(ChronoUnit.MICROS); }
    private static String id(String id) {
        if (id==null || !id.matches("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}")) throw new IllegalArgumentException("Invalid identifier");
        return id;
    }
    private static ResumeException unavailable(String code) { return new ResumeException(503,code,"PDF 暂时无法生成，已保存内容不受影响，请稍后重试"); }
    private DocumentRow owned(String resumeId,boolean lock) {
        var doc=(lock?resumes.lockDocument(id(resumeId)):resumes.findDocument(id(resumeId))).orElseThrow(ResumeException::missing);
        accounts.requireOwner("USER",doc.owner());
        if (!"ACTIVE".equals(doc.state())) throw ResumeException.missing();
        return doc;
    }
    private DocumentRow workerDocument(ExportRow row) {
        var doc=resumes.lockDocument(row.resumeId()).orElseThrow(ResumeException::missing);
        if (!"ACTIVE".equals(doc.state()) || !doc.owner().equals(row.owner())) throw ResumeException.missing();
        return doc;
    }
    private RevisionRow revision(DocumentRow doc,String versionId,String revisionId) {
        var version=resumes.findVersion(id(versionId)).orElseThrow(ResumeException::missing);
        var revision=resumes.findRevision(id(revisionId)).orElseThrow(ResumeException::missing);
        if (!version.resumeId().equals(doc.id()) || !revision.versionId().equals(version.id())) throw ResumeException.missing();
        return revision;
    }
    private ExportRow ownedExport(DocumentRow doc,String exportId) {
        var row=exports.find(id(exportId),false).orElseThrow(ResumeException::missing);
        if (!row.owner().equals(doc.owner()) || !row.resumeId().equals(doc.id())) throw ResumeException.missing();
        if ("CANDIDATE".equals(row.scope())) candidateTask(doc,row.candidateTaskId(),false);
        return row;
    }
    private TaskRow candidateTask(DocumentRow doc,String taskId,boolean lock) {
        var task=(lock?resumes.lockTask(id(taskId)):resumes.findTask(id(taskId))).orElseThrow(ResumeException::missing);
        if (!task.owner().equals(doc.owner()) || !task.resumeId().equals(doc.id()) || !"CANDIDATE".equals(task.kind())
                || !Set.of("READY","BLOCKED","CONFIRMED").contains(task.state()) || task.payloadJson()==null) throw ResumeException.missing();
        return task;
    }
    private RenderIdentity identity() {
        try { return renderer.identity(); } catch (RenderException e) { throw unavailable(e.code()); }
    }
    private RenderIdentity readableIdentity() {
        try { return renderer.identity(); } catch (RuntimeException unavailable) { return null; }
    }
    private ExportView view(ExportRow row,DocumentRow doc,RenderIdentity currentIdentity) {
        var snapshot=ContractJson.read(row.snapshotJson(),RenderSnapshot.class);
        boolean current="SAVED".equals(row.scope()) && Objects.equals(doc.currentVersion(),row.versionId())
            && Objects.equals(doc.currentRevision(),row.revision()) && Objects.equals(snapshot.identity(),currentIdentity);
        return new ExportView(row.id(),row.resumeId(),row.versionId(),row.revision(),row.inputHash(),row.status(),row.errorCode(),
            row.createdAt(),row.updatedAt(),current,row.scope(),row.pdfSha256());
    }
    @Override public ExportView request(String resumeId,ExportRequest request) {
        String owner=accounts.currentUser().userId();
        RenderIdentity frozen=reads.execute(s->{var doc=owned(resumeId,false);
            var r=revision(doc,request.versionId(),request.revision());return historicalIdentity(doc,r);});
        RenderIdentity resource=frozen==null?identity():frozen;
        start();
        return writes.execute(s->{
            guard.requireActiveUserForWrite(owner);var doc=owned(resumeId,true);var r=revision(doc,request.versionId(),request.revision());
            // Recheck under the document lock: another save/export may have completed during identity lookup.
            RenderIdentity prior=historicalIdentity(doc,r);
            RenderIdentity expected=prior==null?resource:prior;
            return enqueue(doc,new RenderSnapshot(owner,doc.id(),r.versionId(),r.id(),"SAVED",null,
                ContractJson.read(r.documentJson(),ResumeDocument.class),r.basisJson()==null?null:ContractJson.read(r.basisJson(),InputBasis.class),expected));
        });
    }
    /** Trusted D worker entry. Owner comes from a persisted, authorized generation, never an HTTP field. */
    public ExportView requestForGeneration(String owner,String resumeId,String versionId,String revisionId) {
        RenderIdentity frozen=reads.execute(s->{var doc=generationDocument(owner,resumeId,false);
            return historicalIdentity(doc,revision(doc,versionId,revisionId));});
        RenderIdentity resource=frozen==null?identity():frozen;
        start();
        return writes.execute(s->{
            guard.requireActiveUserForWrite(owner);var doc=generationDocument(owner,resumeId,true);
            var r=revision(doc,versionId,revisionId);var prior=historicalIdentity(doc,r);
            return enqueue(doc,new RenderSnapshot(owner,doc.id(),r.versionId(),r.id(),"SAVED",null,
                ContractJson.read(r.documentJson(),ResumeDocument.class),r.basisJson()==null?null:ContractJson.read(r.basisJson(),InputBasis.class),prior==null?resource:prior));
        });
    }
    private DocumentRow generationDocument(String owner,String resumeId,boolean lock) {
        var doc=(lock?resumes.lockDocument(id(resumeId)):resumes.findDocument(id(resumeId))).orElseThrow(ResumeException::missing);
        if(!Objects.equals(owner,doc.owner()) || !"ACTIVE".equals(doc.state()))throw ResumeException.missing();
        return doc;
    }
    /** Status polling deliberately does not resolve mutable render resources or require request-thread authentication. */
    public ExportView getForGeneration(String owner,String resumeId,String exportId) {
        reads.execute(s->{ownedExport(generationDocument(owner,resumeId,false),exportId);return null;});
        start();
        var observed=exports.find(exportId,false);
        if(observed.isPresent() && orphaned(observed.get()))writes.executeWithoutResult(s->{
            guard.requireActiveUserForWrite(owner);var doc=generationDocument(owner,resumeId,true);
            var row=exports.find(exportId,true).orElseThrow(ResumeException::missing);
            if(!row.owner().equals(doc.owner()) || !row.resumeId().equals(doc.id()))throw ResumeException.missing();
            if(orphaned(row))exports.finish(row.id(),token,null,null,"WORKER_INTERRUPTED",now());
        });
        return reads.execute(s->{var doc=generationDocument(owner,resumeId,false);return view(ownedExport(doc,exportId),doc,null);});
    }
    private RenderIdentity historicalIdentity(DocumentRow doc,RevisionRow revision) {
        if (Objects.equals(doc.currentVersion(),revision.versionId()) && Objects.equals(doc.currentRevision(),revision.id())) return null;
        // Includes failures: retrying an old snapshot must not silently substitute today's resources.
        var prior=exports.list(doc.id(),revision.versionId(),revision.id());
        return prior.isEmpty()?null:ContractJson.read(prior.getFirst().snapshotJson(),RenderSnapshot.class).identity();
    }
    @Override public ExportView candidate(String resumeId,String taskId) {
        String owner=accounts.currentUser().userId();
        reads.execute(s->{candidateTask(owned(resumeId,false),taskId,false);return null;});
        RenderIdentity resource=identity();
        start();
        return writes.execute(s->{
            guard.requireActiveUserForWrite(owner);var doc=owned(resumeId,true);var task=candidateTask(doc,taskId,true);
            var c=ContractJson.read(task.payloadJson(),CandidateEnvelope.class);
            if (!c.expiresAt().isAfter(now()) || !Objects.equals(doc.currentVersion(),c.baseVersionId())
                    || !Objects.equals(doc.currentRevision(),c.baseRevision())) throw ResumeException.conflict();
            return enqueue(doc,new RenderSnapshot(owner,doc.id(),c.baseVersionId(),c.baseRevision(),"CANDIDATE",taskId,c.candidateDocument(),c.basis(),resource));
        });
    }
    private ExportView enqueue(DocumentRow doc,RenderSnapshot snapshot) {
        String hash=ContractDigests.sha256(snapshot);var cached=exports.cached(doc.owner(),doc.id(),hash);
        if (cached.isPresent()) {
            if (orphaned(cached.get())) exports.finish(cached.get().id(),token,null,null,"WORKER_INTERRUPTED",now());
            else return view(cached.get(),doc,snapshot.identity());
        }
        if (!available || !exports.ownsCoordinator()) throw unavailable("WORKER_UNAVAILABLE");
        if (!capacity.tryAcquire()) throw unavailable("BUSY");
        String exportId=UUID.randomUUID().toString();Instant time=now();
        var row=new ExportRow(exportId,doc.owner(),doc.id(),snapshot.versionId(),snapshot.revision(),snapshot.scope(),
            snapshot.candidateTaskId(),hash,ContractJson.write(snapshot),"QUEUED",null,null,token,time,time);
        Work job=new Work(row,snapshot);work.put(exportId,job);
        try {
            exports.insert(row);
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() {
                    try { executor.execute(job); }
                    catch (RejectedExecutionException stopped) { fail(row,"WORKER_INTERRUPTED");job.finished(); }
                }
                @Override public void afterCompletion(int status) { if(status!=STATUS_COMMITTED)job.finished(); }
            });
            return view(row,doc,snapshot.identity());
        } catch(RuntimeException error) {job.finished();throw error;}
    }
    @Override public ExportView get(String resumeId,String exportId) {
        accounts.currentUser();reads.execute(s->{ownedExport(owned(resumeId,false),exportId);return null;});
        start();
        repairOrphan(resumeId,exportId);
        RenderIdentity resource=readableIdentity();
        return reads.execute(s->{var doc=owned(resumeId,false);return view(ownedExport(doc,exportId),doc,resource);});
    }
    private boolean orphaned(ExportRow row) {
        return Set.of("QUEUED","RUNNING").contains(row.status()) && token.equals(row.workerToken())
            && !work.containsKey(row.id()) && available && exports.ownsCoordinator();
    }
    private void repairOrphan(String resumeId,String exportId) {
        var observed=exports.find(exportId,false);
        if(observed.isEmpty() || !orphaned(observed.get()))return;
        String owner=accounts.currentUser().userId();
        writes.executeWithoutResult(s->{guard.requireActiveUserForWrite(owner);var doc=owned(resumeId,true);
            var row=exports.find(exportId,true).orElseThrow(ResumeException::missing);
            if(!row.owner().equals(doc.owner()) || !row.resumeId().equals(doc.id()))throw ResumeException.missing();
            if(orphaned(row))exports.finish(row.id(),token,null,null,"WORKER_INTERRUPTED",now());});
    }
    @Override public List<ExportView> list(String resumeId,String versionId,String revision) {
        accounts.currentUser();reads.execute(s->{revision(owned(resumeId,false),versionId,revision);return null;});
        RenderIdentity resource=readableIdentity();
        return reads.execute(s->{var doc=owned(resumeId,false);revision(doc,versionId,revision);
            return exports.list(doc.id(),versionId,revision).stream().map(row->view(row,doc,resource)).toList();});
    }
    @Override public PdfDownload file(String resumeId,String exportId,boolean download) {
        accounts.currentUser();return reads.execute(s->{
            var doc=owned(resumeId,false);var row=ownedExport(doc,exportId);
            if (download && !"SAVED".equals(row.scope())) throw new ResumeException(409,"CANDIDATE_NOT_SAVED","候选尚未保存，不能作为正式简历下载");
            if (!"SUCCEEDED".equals(row.status())) throw new ResumeException(409,"EXPORT_NOT_READY","PDF 尚未生成成功，请等待或重试");
            byte[] bytes=exports.bytes(row.id());
            if (bytes==null || !sha(bytes).equals(row.pdfSha256())) throw unavailable("PDF_INVALID");
            return new PdfDownload(bytes,"resume-"+row.versionId()+"-"+row.revision()+".pdf",row.pdfSha256());
        });
    }
    private static String sha(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
    private void fail(ExportRow row,String code) {
        try { failures.executeWithoutResult(s->{guard.requireActiveUserForWrite(row.owner());workerDocument(row);
            exports.find(row.id(),true).ifPresent(found->exports.finish(row.id(),token,null,null,code,now()));});
        } catch (RuntimeException unavailableOrDeleted) { /* deletion wins; startup recovery handles storage loss */ }
    }
    private final class Work implements Runnable {
        final ExportRow row;final RenderSnapshot snapshot;final AtomicBoolean released=new AtomicBoolean();
        volatile boolean cancelled;volatile Thread thread;
        Work(ExportRow row,RenderSnapshot snapshot){this.row=row;this.snapshot=snapshot;}
        void finished(){if(released.compareAndSet(false,true)){work.remove(row.id(),this);capacity.release();}}
        synchronized void cancel(){cancelled=true;Thread active=thread;if(active!=null)active.interrupt();else if(executor.remove(this))finished();}
        @Override public void run(){
            synchronized(this){thread=Thread.currentThread();}
            try {
                if(cancelled || !available || !exports.ownsCoordinator())return;
                writes.executeWithoutResult(s->{guard.requireActiveUserForWrite(row.owner());var doc=workerDocument(row);
                    var stored=exports.find(row.id(),true).orElseThrow(ResumeException::missing);
                    if(!stored.inputHash().equals(row.inputHash()))throw ResumeException.conflict();
                    if("CANDIDATE".equals(row.scope()))candidateTask(doc,row.candidateTaskId(),true);
                    exports.running(row.id(),token,now());});
                if(cancelled)return;
                RenderedPdf rendered;
                if(snapshot.document().photo()!=null && photos!=null){
                    byte[] photo=photos.read(row.owner(),row.resumeId(),snapshot.document().photo());
                    rendered=renderer.render(snapshot.document(),snapshot.identity(),photo);
                }else rendered=renderer.render(snapshot.document(),snapshot.identity());
                byte[] bytes=rendered.bytes();
                if(bytes.length<8 || bytes.length>=16*1024*1024 || !new String(bytes,0,5,java.nio.charset.StandardCharsets.US_ASCII).equals("%PDF-")
                        || !sha(bytes).equals(rendered.sha256()))throw new RenderException("PDF_INVALID");
                if(cancelled || Thread.currentThread().isInterrupted())return;
                if(!exports.ownsCoordinator())throw new RenderException("WORKER_INTERRUPTED");
                writes.executeWithoutResult(s->{guard.requireActiveUserForWrite(row.owner());var doc=workerDocument(row);
                    var stored=exports.find(row.id(),true).orElseThrow(ResumeException::missing);
                    if(!stored.inputHash().equals(row.inputHash()))throw ResumeException.conflict();
                    if("CANDIDATE".equals(row.scope()))candidateTask(doc,row.candidateTaskId(),true);
                    exports.finish(row.id(),token,bytes,rendered.sha256(),null,now());});
            }catch(RenderException error){if(!cancelled)fail(row,error.code());}
            catch(RuntimeException error){if(!cancelled)fail(row,error instanceof ResumeException r?r.code():"RENDERER_UNAVAILABLE");}
            finally{synchronized(this){thread=null;finished();}}
        }
    }
    private boolean cancel(Predicate<Work> selected){work.values().stream().filter(selected).forEach(Work::cancel);return work.values().stream().noneMatch(selected);}
    public boolean cancelResume(String resumeId){return cancel(w->w.row.resumeId().equals(resumeId));}
    public boolean cancelOwner(String owner){return cancel(w->w.row.owner().equals(owner));}
    public boolean cancelCandidate(String taskId){return cancel(w->Objects.equals(w.row.candidateTaskId(),taskId));}
    @PreDestroy public void close(){
        closed=true;available=false;cancel(w->true);executor.shutdownNow();
        try { if(!executor.awaitTermination(65,TimeUnit.SECONDS))return; }
        catch(InterruptedException interrupted){Thread.currentThread().interrupt();return;}
        exports.releaseCoordinator();
    }
}
