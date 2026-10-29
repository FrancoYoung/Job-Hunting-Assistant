package com.jobassistant.modules.resume.service;

import java.util.*;
import java.util.concurrent.*;
import java.util.function.Predicate;

/** Tracks both the provider and its consumer until neither can retain private photo bytes. */
final class PhotoCallGate implements AutoCloseable {
    private final ThreadPoolExecutor executor = new ThreadPoolExecutor(2, 2, 0, TimeUnit.MILLISECONDS,
        new ArrayBlockingQueue<>(4), r -> { var t = new Thread(r, "resume-photo-provider"); t.setDaemon(true); return t; });
    private final Set<Operation> active = new HashSet<>();
    // Kept for this service lifetime: a request that passed authorization before deletion cannot register afterwards.
    private final Set<String> blockedOwners = new HashSet<>(), blockedResumes = new HashSet<>();
    private boolean closed;

    synchronized Operation open(String owner, String resume) {
        if (closed || blockedOwners.contains(owner) || blockedResumes.contains(resume)) throw failure("PHOTO_INTERRUPTED");
        if (active.size() >= 6) throw failure("BUSY");
        var operation = new Operation(owner, resume); active.add(operation); return operation;
    }

    final class Operation implements AutoCloseable {
        private final String owner, resume;
        private FutureTask<?> future;
        private Runnable work;
        private boolean workerDone = true, callerDone, cancelled;
        private Operation(String owner, String resume) { this.owner = owner; this.resume = resume; }

        <T> T call(Callable<T> action, long seconds) {
            FutureTask<T> submitted = new FutureTask<>(action);
            synchronized (PhotoCallGate.this) {
                requireActive();
                if (future != null) throw new IllegalStateException("Photo operation already called provider");
                future = submitted; workerDone = false;
                work = () -> {
                    try { submitted.run(); }
                    finally { synchronized (PhotoCallGate.this) { workerDone = true; releaseIfDone(); } }
                };
                try { executor.execute(work); }
                catch (RejectedExecutionException busy) { workerDone = true; submitted.cancel(false); throw failure("BUSY"); }
            }
            try {
                T result = submitted.get(seconds, TimeUnit.SECONDS);
                requireActive(); return result;
            } catch (TimeoutException timeout) { cancel(); throw failure("PHOTO_TIMEOUT"); }
            catch (InterruptedException interrupted) { cancel(); Thread.currentThread().interrupt(); throw failure("PHOTO_INTERRUPTED"); }
            catch (CancellationException interrupted) { throw failure("PHOTO_INTERRUPTED"); }
            catch (ExecutionException failed) {
                if (failed.getCause() instanceof ResumeException known) throw known;
                throw failure("PHOTO_DEPENDENCY_NOT_READY");
            }
        }

        void requireActive() {
            synchronized (PhotoCallGate.this) {
                if (cancelled || callerDone) throw failure("PHOTO_INTERRUPTED");
            }
        }
        private void cancel() {
            synchronized (PhotoCallGate.this) {
                cancelled = true;
                if (future != null) {
                    future.cancel(true);
                    // Future cancellation can finish before an interrupt-ignoring provider exits.
                    if (executor.remove(work)) workerDone = true;
                }
                releaseIfDone();
            }
        }
        private void releaseIfDone() {
            if (callerDone && workerDone) {
                active.remove(this); future = null; work = null;
            }
        }
        @Override public void close() {
            synchronized (PhotoCallGate.this) { callerDone = true; releaseIfDone(); }
        }
    }

    private boolean cancel(Predicate<Operation> selected) {
        for (var operation : List.copyOf(active)) if (selected.test(operation)) operation.cancel();
        return active.stream().noneMatch(selected);
    }
    synchronized boolean cancelOwner(String owner) { blockedOwners.add(owner); return cancel(o -> o.owner.equals(owner)); }
    synchronized boolean cancelResume(String resume) { blockedResumes.add(resume); return cancel(o -> o.resume.equals(resume)); }
    static ResumeException failure(String code) { return new ResumeException(503, code, "照片服务暂不可用，已有内容与照片不受影响"); }
    @Override public synchronized void close() { closed = true; cancel(o -> true); executor.shutdownNow(); }
}
