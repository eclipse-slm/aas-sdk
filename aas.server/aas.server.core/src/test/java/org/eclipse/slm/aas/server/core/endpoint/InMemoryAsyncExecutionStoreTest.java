package org.eclipse.slm.aas.server.core.endpoint;

import org.eclipse.digitaltwin.aas4j.v3.model.ExecutionState;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationResult;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InMemoryAsyncExecutionStoreTest {

    private static final Instant T0 = Instant.parse("2026-12-05T10:00:00Z");

    private static AsyncExecution execution(String handleId) {
        return AsyncExecution.builder().handleId(handleId).endpoint("/api").submodelId("urn:sm")
                .idShortPath(IdShortPath.parse("Add")).principal("alice").createdAt(T0).timeoutAt(T0.plusSeconds(60)).build();
    }

    private static AsyncExecution finished(AsyncExecution execution, Instant at, Duration ttl) {
        return execution.toBuilder().state(ExecutionState.COMPLETED)
                .result(new DefaultOperationResult.Builder().executionState(ExecutionState.COMPLETED).success(true)
                        .build())
                .finishedAt(at).expiresAt(at.plus(ttl)).build();
    }

    @Test
    void addsFindsAndRemovesExecutionsUpToTheLimit() {
        var store = new InMemoryAsyncExecutionStore(Clock.fixed(T0, ZoneOffset.UTC));

        assertThat(store.add(execution("a"), 2)).isTrue();
        assertThat(store.add(execution("b"), 2)).isTrue();
        assertThat(store.add(execution("c"), 2)).isFalse();
        assertThat(store.find("a")).contains(execution("a"));
        assertThat(store.find("c")).isEmpty();
        assertThatThrownBy(() -> store.add(execution("a"), 5)).isInstanceOf(IllegalArgumentException.class);

        store.remove("a");
        assertThat(store.find("a")).isEmpty();
        assertThat(store.size()).isEqualTo(1);
        assertThat(store.add(execution("c"), 2)).isTrue();
    }

    @Test
    void updatesOnlyUnfinishedExecutions() {
        var store = new InMemoryAsyncExecutionStore(Clock.fixed(T0, ZoneOffset.UTC));
        var execution = execution("a");
        store.add(execution, 10);

        var running = execution.toBuilder().state(ExecutionState.RUNNING).build();
        assertThat(store.update(running)).isTrue();
        assertThat(store.find("a").orElseThrow().state()).isEqualTo(ExecutionState.RUNNING);
        var completed = finished(execution, T0, Duration.ofMinutes(1));
        assertThat(store.update(completed)).isTrue();
        // the first final state wins
        assertThat(store.update(execution.toBuilder().state(ExecutionState.TIMEOUT)
                .result(new DefaultOperationResult.Builder().executionState(ExecutionState.TIMEOUT).build())
                .finishedAt(T0).expiresAt(T0).build())).isFalse();
        assertThat(store.update(running)).isFalse();
        assertThat(store.find("a")).contains(completed);
        assertThat(store.update(execution("unknown"))).isFalse();
        assertThat(store.find("unknown")).isEmpty();
    }

    @Test
    void expiresFinishedExecutionsAfterTheirExpiry() {
        var clock = new Clock() {
            Instant now = T0;

            @Override
            public ZoneOffset getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return now;
            }
        };
        var store = new InMemoryAsyncExecutionStore(clock);
        store.add(execution("finished"), 2);
        store.add(execution("running"), 2);
        store.update(finished(execution("finished"), T0, Duration.ofMinutes(10)));

        clock.now = T0.plus(Duration.ofMinutes(10));
        assertThat(store.find("finished")).isPresent();
        assertThat(store.add(execution("third"), 2)).isFalse();

        clock.now = clock.now.plusMillis(1);
        assertThat(store.find("finished")).isEmpty();
        assertThat(store.find("running")).isPresent();
        assertThat(store.add(execution("third"), 2)).isTrue();
    }

    @Test
    void executionsValidateTheirFinishedValues() {
        assertThatThrownBy(() -> execution("a").toBuilder().finishedAt(T0).build())
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AsyncExecution.builder().handleId("a").build())
                .isInstanceOf(NullPointerException.class);
        var execution = execution("a");
        assertThat(execution.state()).isEqualTo(ExecutionState.INITIATED);
        assertThat(execution.principal()).contains("alice");
        assertThat(execution.endpoint()).isEqualTo("/api");
        assertThatThrownBy(() -> execution.toBuilder().endpoint(null).build())
                .isInstanceOf(NullPointerException.class);
        assertThat(execution.result()).isEmpty();
        assertThat(execution.isFinished()).isFalse();
        assertThat(execution.isExpiredAt(T0.plus(Duration.ofDays(1)))).isFalse();
        assertThat(execution.toBuilder().build()).isEqualTo(execution).hasSameHashCodeAs(execution);
    }

    @Test
    void asyncOperationsKeepAConfiguredStore() {
        assertThat(AsyncOperations.defaults().store()).isEmpty();
        var store = new InMemoryAsyncExecutionStore();
        assertThat(AsyncOperations.builder().store(store).build().store()).containsSame(store);
        assertThatThrownBy(() -> AsyncOperations.builder().store(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void theCapacityCheckOfAddIsAtomic() throws Exception {
        var store = new InMemoryAsyncExecutionStore(Clock.fixed(T0, ZoneOffset.UTC));
        var added = new java.util.concurrent.atomic.AtomicInteger();
        var start = new java.util.concurrent.CountDownLatch(1);
        try (var threads = java.util.concurrent.Executors.newFixedThreadPool(16)) {
            for (var i = 0; i < 200; i++) {
                var id = "h" + i;
                threads.execute(() -> {
                    try {
                        start.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    if (store.add(execution(id), 50)) {
                        added.incrementAndGet();
                    }
                });
            }
            start.countDown();
        }
        assertThat(added).hasValue(50);
        assertThat(store.size()).isEqualTo(50);
    }

    @Test
    void asyncOperationsLimitTheTimeoutAClientMayAskFor() {
        assertThat(AsyncOperations.defaults().maxTimeout()).isEqualTo(Duration.ofHours(24));
        assertThat(AsyncOperations.builder().maxTimeout(Duration.ofMinutes(5)).defaultTimeout(Duration.ofMinutes(5))
                .build().maxTimeout()).isEqualTo(Duration.ofMinutes(5));
        assertThatThrownBy(() -> AsyncOperations.builder().maxTimeout(Duration.ofMinutes(5)).build())
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("defaultTimeout");
        assertThatThrownBy(() -> AsyncOperations.builder().maxTimeout(Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
