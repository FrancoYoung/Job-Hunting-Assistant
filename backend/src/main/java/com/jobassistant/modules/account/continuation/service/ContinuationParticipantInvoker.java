package com.jobassistant.modules.account.continuation.service;

import jakarta.annotation.PreDestroy;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.concurrent.DelegatingSecurityContextCallable;
import org.springframework.stereotype.Component;

/** Bounded calls: a cancelled/late participant result can never reach the A result-publication code. */
@Component
public class ContinuationParticipantInvoker {
    private final ThreadPoolExecutor executor;
    private final long timeoutMillis;
    public ContinuationParticipantInvoker(@Value("${account.continuation.participant-timeout-ms:15000}") long timeoutMillis) {
        if(timeoutMillis<1||timeoutMillis>60000) throw new IllegalArgumentException("Participant timeout must be 1–60000 ms");
        this.timeoutMillis=timeoutMillis;
        AtomicInteger sequence=new AtomicInteger();
        executor=new ThreadPoolExecutor(4,4,0,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<>(32),task -> {
            Thread thread=new Thread(task,"account-continuation-"+sequence.incrementAndGet()); thread.setDaemon(true); return thread;
        },new ThreadPoolExecutor.AbortPolicy());
    }
    public <T> T invoke(Supplier<T> callback) {
        // Copy the context container per call. Never pass the servlet thread's mutable SecurityContext to a pool thread.
        var captured=SecurityContextHolder.createEmptyContext();
        captured.setAuthentication(SecurityContextHolder.getContext().getAuthentication());
        var delegated=new DelegatingSecurityContextCallable<T>(callback::get,captured);
        Future<T> future;
        try {
            future=executor.submit(() -> {
                try { return delegated.call(); } finally { SecurityContextHolder.clearContext(); }
            });
        } catch(RejectedExecutionException busy) { throw failure("PARTICIPANT_BUSY","接续服务繁忙，请稍后重试"); }
        try { return future.get(timeoutMillis,TimeUnit.MILLISECONDS); }
        catch(TimeoutException timeout) { future.cancel(true); throw failure("PARTICIPANT_TIMEOUT","接续服务响应超时，可稍后重试同一任务"); }
        catch(InterruptedException interrupted) { future.cancel(true); Thread.currentThread().interrupt(); throw failure("PARTICIPANT_TIMEOUT","接续请求已中断，可稍后重试"); }
        catch(ExecutionException failed) { throw failure("PARTICIPANT_FAILED","接续暂未完成，请稍后重试"); }
    }
    private static ContinuationHttpException failure(String code,String message) { return new ContinuationHttpException(HttpStatus.SERVICE_UNAVAILABLE,code,message,null); }
    @PreDestroy public void close() { executor.shutdownNow(); }
}
