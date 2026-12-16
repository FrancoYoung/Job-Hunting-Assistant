package com.jobassistant.modules.aitools.service;

import com.jobassistant.modules.account.api.orchestration.BackgroundResumeAdoption;
import com.jobassistant.modules.aitools.repository.ResumeAdoptionQueue;
import com.jobassistant.shared.error.ModuleApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import jakarta.annotation.PreDestroy;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import java.util.concurrent.*;
import org.springframework.stereotype.Component;

@Component
@Profile("mysql")
public class ResumeAdoptionWorker {
    private final ResumeAdoptionQueue queue;
    private final BackgroundResumeAdoption publication;
    private final boolean enabled;
    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(
        Thread.ofPlatform().name("resume-adoption").daemon(true).factory());
    private static final int MAX_ATTEMPTS = 8;
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ResumeAdoptionWorker.class);

    public ResumeAdoptionWorker(ResumeAdoptionQueue queue, BackgroundResumeAdoption publication,
                                @Value("${aitools.adoption.worker-enabled:true}") boolean enabled) {
        this.queue = queue; this.publication = publication; this.enabled = enabled;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        if (enabled) executor.scheduleWithFixedDelay(() -> {
            try { runOnce(); }
            catch (RuntimeException error) { log.warn("Resume adoption queue unavailable: {}", error.getClass().getSimpleName()); }
        }, 1, 1, TimeUnit.SECONDS);
    }
    @PreDestroy public void stop() { executor.shutdownNow(); }

    public boolean runOnce() {
        var claimed = queue.claim();
        if (claimed.isEmpty()) return false;
        var job = claimed.get();
        if (!job.owner().startsWith("USER:") || job.owner().length() == 5) {
            queue.finish(job, "FAILED", "自动采纳的账号记录无效。");
            return true;
        }
        try {
            publication.confirm(job.owner().substring(5), job.resumeId(), job.taskId());
        } catch (ModuleApiException error) {
            boolean retry = job.attempts() < MAX_ATTEMPTS && (error.httpStatus() >= 500 || error.httpStatus() == 429
                || error.httpStatus() == 408 || "RESUME_CONFIRMING".equals(error.errorCode()));
            queue.finish(job, retry ? "PENDING" : "FAILED", retry ? "正式保存尚未确认，系统将重试。"
                : job.attempts() >= MAX_ATTEMPTS ? "多次重试后仍未完成自动采纳，请打开简历手动确认保存。" : error.getMessage());
            return true;
        } catch (RuntimeException transientFailure) {
            boolean retry = job.attempts() < MAX_ATTEMPTS;
            queue.finish(job, retry ? "PENDING" : "FAILED",
                retry ? "正式保存尚未确认，系统将重试。" : "多次重试后仍未完成自动采纳，请打开简历手动确认保存。");
            return true;
        }
        queue.finish(job, "DONE", null);
        return true;
    }
}
