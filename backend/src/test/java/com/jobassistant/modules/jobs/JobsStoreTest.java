package com.jobassistant.modules.jobs;

import com.jobassistant.modules.jobs.domain.JobModels.Kind;
import com.jobassistant.modules.jobs.repository.LocalJobsStore;
import com.jobassistant.modules.jobs.service.JobsException;
import org.junit.jupiter.api.Test;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;

class JobsStoreTest {
    @Test void optimisticUpdatesHaveExactlyOneWinner() throws Exception {
        var store = new LocalJobsStore(); store.save(Kind.JD, "id", "alice", 0, "{}");
        try (var pool = Executors.newFixedThreadPool(2)) {
            var gate = new CountDownLatch(1);
            Callable<Boolean> update = () -> { gate.await(); try { store.save(Kind.JD, "id", "alice", 1, "{\"changed\":true}"); return true; } catch (JobsException e) { return false; } };
            var a = pool.submit(update); var b = pool.submit(update); gate.countDown();
            assertThat(a.get() ^ b.get()).isTrue();
            assertThat(store.find(Kind.JD, "id").orElseThrow().revision()).isEqualTo(2);
        }
    }
    @Test void ownerAndDeleteRevisionAreGuarded() {
        var store = new LocalJobsStore(); store.save(Kind.JD, "id", "alice", 0, "{}");
        assertThatThrownBy(() -> store.save(Kind.JD, "id", "bob", 1, "{}")).isInstanceOf(JobsException.class);
        assertThatThrownBy(() -> store.delete(Kind.JD, "id", 3)).isInstanceOf(JobsException.class);
        store.delete(Kind.JD, "id", 1); assertThat(store.find(Kind.JD, "id")).isEmpty();
        assertThat(store.mode()).isEqualTo("LOCAL_VOLATILE");
    }
}
