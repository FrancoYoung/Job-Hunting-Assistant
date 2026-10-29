package com.jobassistant.modules.resume.service.ai;

import com.jobassistant.modules.resume.service.ResumeException;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

/** Bounded calls; cancellation never releases capacity before an uncooperative running provider actually exits. */
final class AiCallGate implements AutoCloseable {
    private final ThreadPoolExecutor executor=new ThreadPoolExecutor(2,2,0,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<>(4),r->{var t=new Thread(r,"resume-ai-provider");t.setDaemon(true);return t;});
    private final Semaphore capacity=new Semaphore(6);
    private final ConcurrentMap<Work<?>,Boolean> active=new ConcurrentHashMap<>();
    private final Object lifecycle=new Object();
    private final Set<String> closedOwners=new HashSet<>(),closedResumes=new HashSet<>();
    private boolean closed;
    private final class Work<T> implements Runnable {
        final String owner,resume;final FutureTask<T> future;final Runnable completed;final AtomicBoolean released=new AtomicBoolean();boolean submitted;
        Work(String owner,String resume,Callable<T> action,Runnable completed){this.owner=owner;this.resume=resume;this.completed=completed;future=new FutureTask<>(action);}
        synchronized void submit(){if(released.get())return;executor.execute(this);submitted=true;}
        public void run(){try{future.run();}finally{release();}}
        void release(){if(released.compareAndSet(false,true)){active.remove(this);capacity.release();completed.run();}}
        synchronized void cancel(){future.cancel(true);if(!submitted||executor.remove(this))release();}
    }
    <T> T call(String owner,String resume,Callable<T> action,long seconds){return call(owner,resume,action,seconds,()->{});}
    <T> T call(String owner,String resume,Callable<T> action,long seconds,Runnable completed){
        final Work<T> work;
        synchronized(lifecycle){
            // Deletion seals admission before scanning existing calls. A request that passed its
            // earlier ownership read cannot register new external work after cleanup returned.
            if(closed||closedOwners.contains(owner)||closedResumes.contains(resume)){completed.run();throw failure("AI_INTERRUPTED");}
            if(!capacity.tryAcquire()){completed.run();throw failure("AI_BUSY");}
            work=new Work<T>(owner,resume,action,completed);active.put(work,true);
            try{work.submit();}catch(RejectedExecutionException stopped){work.release();throw failure("AI_UNAVAILABLE");}
        }
        try{return work.future.get(seconds,TimeUnit.SECONDS);}
        catch(TimeoutException timeout){work.cancel();throw failure("AI_TIMEOUT");}
        catch(InterruptedException interrupted){work.cancel();Thread.currentThread().interrupt();throw failure("AI_INTERRUPTED");}
        catch(CancellationException cancelled){throw failure("AI_INTERRUPTED");}
        catch(ExecutionException error){if(error.getCause() instanceof ResumeException known)throw known;throw failure("AI_UNAVAILABLE");}
    }
    private boolean cancel(Predicate<Work<?>> selected){active.keySet().stream().filter(selected).forEach(Work::cancel);return active.keySet().stream().noneMatch(selected);}
    boolean cancelOwner(String owner){synchronized(lifecycle){closedOwners.add(owner);return cancel(w->w.owner.equals(owner));}}
    boolean cancelResume(String resume){synchronized(lifecycle){closedResumes.add(resume);return cancel(w->w.resume.equals(resume));}}
    static ResumeException failure(String code){return new ResumeException(503,code,"AI 协作暂不可用，正式内容未被此请求修改");}
    public void close(){synchronized(lifecycle){closed=true;cancel(w->true);executor.shutdownNow();}}
}
