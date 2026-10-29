package com.jobassistant.modules.resume.service.ai;

import com.jobassistant.modules.resume.service.ResumeException;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

/** Deletion admission barrier and real provider lifetime, independent of database publication checks. */
class AiCallGateTest {
    @Test void ownerCleanupBeforeDelayedRegistrationPreventsExternalCall()throws Exception{
        try(var gate=new AiCallGate();var request=Executors.newSingleThreadExecutor()){
            var authorized=new CountDownLatch(1);var register=new CountDownLatch(1);var invocations=new AtomicInteger();
            var pending=request.submit(()->{authorized.countDown();register.await();return gate.call("owner-1","resume-1",()->invocations.incrementAndGet(),5);});
            assertThat(authorized.await(2,TimeUnit.SECONDS)).isTrue();
            // The request passed an earlier ownership read, but has not registered its provider call.
            assertThat(gate.cancelOwner("owner-1")).isTrue();register.countDown();
            assertThatThrownBy(()->pending.get(5,TimeUnit.SECONDS)).hasCauseInstanceOf(ResumeException.class);
            assertThat(invocations.get()).isZero();
            assertThatThrownBy(()->gate.call("owner-1","another-resume",()->1,5)).isInstanceOfSatisfying(ResumeException.class,e->assertThat(e.code()).isEqualTo("AI_INTERRUPTED"));
            assertThat(gate.call("other-owner","other-resume",()->7,5)).isEqualTo(7);
        }
    }
    @Test void resumeCleanupSealsOnlyThatResumeAndRunsCompletionCleanupForRejectedCalls(){
        try(var gate=new AiCallGate()){
            var completed=new AtomicInteger();assertThat(gate.cancelResume("removed-resume")).isTrue();
            assertThatThrownBy(()->gate.call("owner-1","removed-resume",()->99,5,completed::incrementAndGet)).isInstanceOf(ResumeException.class);
            assertThat(completed.get()).isEqualTo(1);
            assertThat(gate.call("owner-1","kept-resume",()->8,5)).isEqualTo(8);
            assertThat(gate.cancelResume("removed-resume")).isTrue();
        }
    }
    @Test void cleanupWaitsForUncooperativeProviderToReallyExit()throws Exception{
        var release=new CountDownLatch(1);var entered=new CountDownLatch(1);var interrupted=new CountDownLatch(1);
        try(var gate=new AiCallGate();var request=Executors.newSingleThreadExecutor()){
            var pending=request.submit(()->gate.call("owner-1","resume-1",()->{
                entered.countDown();boolean restore=false;
                while(true)try{release.await();break;}catch(InterruptedException ignored){restore=true;interrupted.countDown();}
                if(restore)Thread.currentThread().interrupt();return 1;
            },30));
            assertThat(entered.await(2,TimeUnit.SECONDS)).isTrue();assertThat(gate.cancelOwner("owner-1")).isFalse();
            assertThat(interrupted.await(2,TimeUnit.SECONDS)).isTrue();assertThatThrownBy(()->pending.get(2,TimeUnit.SECONDS)).hasCauseInstanceOf(ResumeException.class);
            assertThat(gate.cancelOwner("owner-1")).isFalse();
            assertThatThrownBy(()->gate.call("owner-1","new-resume",()->1,5)).isInstanceOf(ResumeException.class);
            release.countDown();long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);
            while(!gate.cancelOwner("owner-1")&&System.nanoTime()<deadline)Thread.sleep(10);
            assertThat(gate.cancelOwner("owner-1")).isTrue();
        }finally{release.countDown();}
    }
}
