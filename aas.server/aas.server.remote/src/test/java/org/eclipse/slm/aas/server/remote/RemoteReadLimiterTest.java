package org.eclipse.slm.aas.server.remote;

import org.eclipse.slm.aas.server.core.error.ServiceUnavailableException;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RemoteReadLimiterTest {

    @Test
    void runsTheReadAndReturnsItsResult() {
        assertThat(new RemoteReadLimiter(1, Duration.ZERO).run("x", () -> "ok")).isEqualTo("ok");
    }

    @Test
    void refusesWith503WhenNoPermitIsFreeInTime() throws Exception {
        var limiter = new RemoteReadLimiter(1, Duration.ofMillis(50));
        var inside = new CountDownLatch(1);
        var leave = new CountDownLatch(1);
        var executor = Executors.newSingleThreadExecutor();
        try {
            executor.submit(() -> limiter.run("first", () -> {
                inside.countDown();
                try {
                    leave.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return null;
            }));
            assertThat(inside.await(5, TimeUnit.SECONDS)).isTrue();

            assertThatThrownBy(() -> limiter.run("second", () -> "no"))
                    .isInstanceOf(ServiceUnavailableException.class);

            leave.countDown();
            executor.shutdown();
            assertThat(executor.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
            assertThat(limiter.run("third", () -> "ok")).isEqualTo("ok");
        } finally {
            leave.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void releasesThePermitWhenTheReadFails() {
        var limiter = new RemoteReadLimiter(1, Duration.ZERO);
        assertThatThrownBy(() -> limiter.run("x", () -> {
            throw new IllegalStateException("boom");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(limiter.run("y", () -> "ok")).isEqualTo("ok");
    }

    @Test
    void zeroMeansUnbounded() {
        var limiter = new RemoteReadLimiter(0, Duration.ZERO);
        assertThat(limiter.run("x", () -> limiter.run("y", () -> "ok"))).isEqualTo("ok");
    }
}
