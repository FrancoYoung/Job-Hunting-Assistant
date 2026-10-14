package com.jobassistant.modules.account.deletion;

import com.jobassistant.modules.account.api.orchestration.*;
import com.jobassistant.modules.account.service.AccountException;
import com.jobassistant.shared.error.ModuleNotReadyException;
import jakarta.annotation.PreDestroy;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.util.concurrent.*;

@Component
@Profile({"mysql & !account-admin-bootstrap", "account-test & !account-admin-bootstrap"})
public class DeletionWorker {
    private final DeletionService service;
    private final DeletionRegistry registry;
    private final DeletionContextAuthority authority;
    private final DeletionProperties properties;
    private final ThreadPoolExecutor calls = new ThreadPoolExecutor(2,2,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(2),
        runnable->{Thread thread=new Thread(runnable,"account-deletion-participant"); thread.setDaemon(true); return thread;},new ThreadPoolExecutor.AbortPolicy());
    private long lastStorageWarning;
    public DeletionWorker(DeletionService service,DeletionRegistry registry,DeletionContextAuthority authority,DeletionProperties properties) {
        this.service=service; this.registry=registry; this.authority=authority; this.properties=properties;
    }
    @Scheduled(fixedDelayString="${account.deletion.poll-delay:1000}")
    public void tick() {
        if (!properties.workerEnabled) return;
        try { for (int count=0;count<4&&runNext();count++) { } }
        catch (RuntimeException unavailable) {
            long now=System.currentTimeMillis(); if (now-lastStorageWarning>60000) {
                org.slf4j.LoggerFactory.getLogger(getClass()).warn("Account deletion worker deferred after a storage failure"); lastStorageWarning=now;
            }
        }
    }
    /** Tests can explicitly drain durable work with scheduled polling disabled. */
    public boolean runNext() {
        var claim=service.claimNext(); if (claim==null) return false;
        if (claim.phase()==DeletionPhase.FINALIZE) {
            try { service.finalizeClaim(claim); }
            catch (RuntimeException failed) {
                boolean dependency=failed instanceof ModuleNotReadyException
                    ||failed instanceof AccountException error&&"DEPENDENCY_NOT_READY".equals(error.code());
                service.failFinalizer(claim,dependency?"DEPENDENCY_NOT_READY":"ACCOUNT_FINALIZATION_FAILED");
            }
            return true;
        }
        var participant=registry.participant(claim.module());
        DeletionParticipantResult result;
        if (participant==null) result=failed(DeletionParticipantResult.State.BLOCKED_DEPENDENCY,"DEPENDENCY_NOT_READY");
        else {
            var context=authority.issue(claim); Future<DeletionParticipantResult> future=null;
            try {
                calls.purge();
                future=calls.submit(()->claim.phase()==DeletionPhase.PREPARE?participant.prepare(context):participant.cleanup(context));
                result=future.get(properties.callTimeout.toMillis(),TimeUnit.MILLISECONDS);
                if (result==null) result=failed(DeletionParticipantResult.State.RETRY_REQUIRED,"PARTICIPANT_RESPONSE_INVALID");
            } catch (TimeoutException timeout) {
                if (future!=null) future.cancel(true); result=failed(DeletionParticipantResult.State.RETRY_REQUIRED,"PARTICIPANT_TIMEOUT");
            } catch (InterruptedException interrupted) {
                if (future!=null) future.cancel(true); Thread.currentThread().interrupt();
                result=failed(DeletionParticipantResult.State.RETRY_REQUIRED,"WORKER_INTERRUPTED");
            } catch (RejectedExecutionException busy) {
                result=failed(DeletionParticipantResult.State.RETRY_REQUIRED,"PARTICIPANT_BUSY");
            } catch (ExecutionException failure) {
                boolean dependency=failure.getCause() instanceof ModuleNotReadyException
                    ||failure.getCause() instanceof AccountException error&&(error.status().value()==501||"DEPENDENCY_NOT_READY".equals(error.code()));
                result=failed(dependency?DeletionParticipantResult.State.BLOCKED_DEPENDENCY:DeletionParticipantResult.State.RETRY_REQUIRED,
                    dependency?"DEPENDENCY_NOT_READY":"PARTICIPANT_FAILED");
            }
        }
        service.finish(claim,result); return true;
    }
    private static DeletionParticipantResult failed(DeletionParticipantResult.State state,String code) {
        return new DeletionParticipantResult(state,code,true);
    }
    @PreDestroy public void stop() { calls.shutdownNow(); }
}
