package org.eclipse.slm.aas.server.core.internal.handler;

import org.eclipse.digitaltwin.aas4j.v3.model.ExecutionState;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationResult;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationResult;
import org.eclipse.slm.aas.server.core.endpoint.AsyncExecution;
import org.eclipse.slm.aas.server.core.endpoint.AsyncOperations;
import org.eclipse.slm.aas.server.core.endpoint.InMemoryAsyncExecutionStore;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AsyncExecutionsTest {

    private static final IdShortPath ADD = IdShortPath.parse("Add");
    private static final RequestContext CTX = RequestContext.builder()
            .apiVersion(org.eclipse.slm.aas.core.version.ApiVersion.V3_2).build();

    private final InMemoryAsyncExecutionStore store = new InMemoryAsyncExecutionStore();

    private AsyncExecutions executions(AsyncOperations.Builder settings) {
        return new AsyncExecutions(settings.store(store).build(), ctx -> "/api", () -> "corr");
    }

    private static Supplier<OperationResult> completed() {
        return () -> new DefaultOperationResult.Builder().success(true).build();
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        var deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("condition not reached");
            }
            Thread.sleep(5);
        }
    }

    private boolean finished(AsyncExecution execution) {
        return store.find(execution.handleId()).map(AsyncExecution::isFinished).orElse(false);
    }

    @Test
    void theTimeoutOfAFinishedExecutionIsCancelledAndReleased() throws Exception {
        var executions = executions(AsyncOperations.builder().defaultTimeout(Duration.ofHours(1)));
        var execution = executions.start("urn:sm", ADD, false, null, CTX, completed());
        assertThat(execution.endpoint()).isEqualTo("/api");
        await(() -> finished(execution));
        await(() -> executions.pendingTimeouts() == 0);
        assertThat(store.find(execution.handleId()).orElseThrow().state()).isEqualTo(ExecutionState.COMPLETED);
        executions.close();
    }

    @Test
    void anExpiredTimeoutEndsTheExecutionAndIsReleasedToo() throws Exception {
        var release = new CountDownLatch(1);
        var executions = executions(AsyncOperations.builder());
        var execution = executions.start("urn:sm", ADD, false, Duration.ofMillis(50), CTX, () -> {
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return new DefaultOperationResult.Builder().success(true).build();
        });
        await(() -> finished(execution));
        assertThat(store.find(execution.handleId()).orElseThrow().state()).isEqualTo(ExecutionState.TIMEOUT);
        await(() -> executions.pendingTimeouts() == 0);
        executions.close();
    }

    @Test
    void clientTimeoutsOverTheMaximumAreRefused() {
        var executions = executions(AsyncOperations.builder().defaultTimeout(Duration.ofSeconds(30))
                .maxTimeout(Duration.ofMinutes(1)));
        assertThatThrownBy(() -> executions.start("urn:sm", ADD, false, Duration.ofMinutes(2), CTX, completed()))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("PT1M");
        assertThat(store.size()).isZero();
        assertThat(executions.start("urn:sm", ADD, false, Duration.ofMinutes(1), CTX, completed())).isNotNull();
        executions.close();
    }

    @Test
    void afterCloseNoExecutionStarts() {
        var executions = executions(AsyncOperations.builder());
        executions.close();
        assertThatThrownBy(() -> executions.start("urn:sm", ADD, false, null, CTX, completed()))
                .isInstanceOf(AsyncExecutions.UnavailableException.class);
        assertThat(store.size()).isZero();
    }
}
