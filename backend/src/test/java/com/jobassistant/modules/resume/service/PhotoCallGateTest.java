package com.jobassistant.modules.resume.service;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

/** Synthetic provider calls only; verifies deletion admission and actual byte-retention lifetime. */
class PhotoCallGateTest {
    @Test void completedOwnerCleanupRejectsRegistrationAfterAnEarlierAuthorizationRead() throws Exception {
        var authorized = new CountDownLatch(1); var register = new CountDownLatch(1); var called = new AtomicInteger();
        var request = Executors.newSingleThreadExecutor();
        try (var gate = new PhotoCallGate()) {
            var pending = request.submit(() -> {
                authorized.countDown(); register.await();
                try (var operation = gate.open("owner", "resume")) { return operation.call(called::incrementAndGet, 5); }
            });
            assertThat(authorized.await(2, TimeUnit.SECONDS)).isTrue();
            assertThat(gate.cancelOwner("owner")).isTrue(); register.countDown();
            interrupted(pending); assertThat(called).hasValue(0);
            assertThatThrownBy(() -> gate.open("owner", "another-resume")).isInstanceOf(ResumeException.class);
            try (var other = gate.open("other-owner", "other-resume")) { assertThat(other.call(() -> 7, 5)).isEqualTo(7); }
        } finally { register.countDown(); request.shutdownNow(); }
    }

    @Test void resumeCancellationSealsOnlyThatResumeAndWaitsForConsumerAfterProviderReturns() {
        try (var gate = new PhotoCallGate()) {
            var operation = gate.open("owner", "removed");
            try {
                assertThat(operation.call(() -> new byte[]{1, 2, 3}, 5)).containsExactly(1, 2, 3);
                assertThat(gate.cancelResume("removed")).as("Consumer is still processing the private result").isFalse();
                assertThatThrownBy(operation::requireActive).isInstanceOf(ResumeException.class);
            } finally { operation.close(); }
            eventually(() -> gate.cancelResume("removed"));
            assertThatThrownBy(() -> gate.open("owner", "removed")).isInstanceOf(ResumeException.class);
            try (var kept = gate.open("owner", "kept")) { assertThat(kept.call(() -> 8, 5)).isEqualTo(8); }
        }
    }

    @Test void cancellationCannotReportCompletionWhileProviderIgnoresInterrupt() throws Exception {
        var entered = new CountDownLatch(1); var release = new CountDownLatch(1); var interrupted = new CountDownLatch(1);
        var request = Executors.newSingleThreadExecutor();
        try (var gate = new PhotoCallGate()) {
            var pending = request.submit(() -> {
                try (var operation = gate.open("owner", "resume")) {
                    return operation.call(() -> { entered.countDown(); hold(release, interrupted); return new byte[]{4}; }, 30);
                }
            });
            assertThat(entered.await(2, TimeUnit.SECONDS)).isTrue();
            assertThat(gate.cancelOwner("owner")).isFalse(); assertThat(interrupted.await(2, TimeUnit.SECONDS)).isTrue();
            interrupted(pending);
            assertThat(gate.cancelOwner("owner")).as("Future cancellation does not terminate the provider").isFalse();
            release.countDown(); eventually(() -> gate.cancelOwner("owner"));
        } finally { release.countDown(); request.shutdownNow(); }
    }

    @Test void timeoutKeepsOccupiedCapacityUntilUncooperativeProviderActuallyExits() throws Exception {
        var entered = new CountDownLatch(1); var release = new CountDownLatch(1); var request = Executors.newSingleThreadExecutor();
        try (var gate = new PhotoCallGate()) {
            var pending = request.submit(() -> {
                try (var operation = gate.open("owner", "resume")) {
                    return operation.call(() -> { entered.countDown(); hold(release, new CountDownLatch(1)); return 1; }, 1);
                }
            });
            assertThat(entered.await(2, TimeUnit.SECONDS)).isTrue();
            assertThatThrownBy(() -> pending.get(3, TimeUnit.SECONDS)).hasCauseInstanceOf(ResumeException.class)
                .satisfies(error -> assertThat(((ResumeException) error.getCause()).code()).isEqualTo("PHOTO_TIMEOUT"));
            var held = new ArrayList<PhotoCallGate.Operation>();
            try {
                for (int i = 0; i < 5; i++) held.add(gate.open("other", "resume-" + i));
                assertThatThrownBy(() -> gate.open("other", "overflow")).isInstanceOfSatisfying(ResumeException.class,
                    error -> assertThat(error.code()).isEqualTo("BUSY"));
            } finally { held.forEach(PhotoCallGate.Operation::close); }
            assertThat(gate.cancelOwner("owner")).isFalse(); release.countDown(); eventually(() -> gate.cancelOwner("owner"));
        } finally { release.countDown(); request.shutdownNow(); }
    }

    @Test void cancellationBeforeSubmissionDoesNotInvokeProviderAndCloseSealsNewCalls() {
        var gate = new PhotoCallGate(); var called = new AtomicInteger();
        try {
            try (var operation = gate.open("owner", "resume")) {
                assertThat(gate.cancelResume("resume")).isFalse();
                assertThatThrownBy(() -> operation.call(called::incrementAndGet, 5)).isInstanceOf(ResumeException.class);
            }
            assertThat(gate.cancelResume("resume")).isTrue(); assertThat(called).hasValue(0);
        } finally { gate.close(); }
        assertThatThrownBy(() -> gate.open("unrelated", "new")).isInstanceOf(ResumeException.class);
    }

    private static void interrupted(Future<?> pending) {
        assertThatThrownBy(() -> pending.get(3, TimeUnit.SECONDS)).hasCauseInstanceOf(ResumeException.class)
            .satisfies(error -> assertThat(((ResumeException) error.getCause()).code()).isEqualTo("PHOTO_INTERRUPTED"));
    }
    private static void hold(CountDownLatch release, CountDownLatch interrupted) {
        boolean restore = false;
        while (true) try { release.await(); break; } catch (InterruptedException ignored) { restore = true; interrupted.countDown(); }
        if (restore) Thread.currentThread().interrupt();
    }
    private static void eventually(BooleanSupplier complete) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (!complete.getAsBoolean() && System.nanoTime() < deadline) {
            try { Thread.sleep(10); } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new AssertionError(interrupted); }
        }
        assertThat(complete.getAsBoolean()).isTrue();
    }
}
