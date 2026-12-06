package org.eclipse.slm.aas.server.core.handler;

import org.eclipse.digitaltwin.aas4j.v3.model.ExecutionState;
import org.eclipse.digitaltwin.aas4j.v3.model.Operation;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationRequest;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationResult;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationResult;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationVariable;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProperty;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.endpoint.AsyncExecution;
import org.eclipse.slm.aas.server.core.endpoint.AsyncExecutionStore;
import org.eclipse.slm.aas.server.core.endpoint.AsyncOperations;
import org.eclipse.slm.aas.server.core.error.ConflictException;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.internal.error.ErrorResponses;
import org.eclipse.slm.aas.server.core.testing.MemoryProviders;
import org.eclipse.slm.aas.server.core.testing.TestSubmodels;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.eclipse.slm.aas.server.core.handler.OperationHandlerTest.OPERATIONS;
import static org.eclipse.slm.aas.server.core.handler.OperationHandlerTest.fullRequest;
import static org.eclipse.slm.aas.server.core.handler.OperationHandlerTest.json;

class AsyncOperationHandlerTest {

    /** A clock the test moves forward. */
    static final class MutableClock extends Clock {
        volatile Instant now = Instant.parse("2026-12-04T10:00:00Z");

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
    }

    private final CountDownLatch release = new CountDownLatch(1);
    private final MutableClock clock = new MutableClock();

    /** a + b; b = 0 → 409; a = -1 waits for {@link #release}, a = -2 for a minute (both interruptibly). */
    private OperationResult add(Operation operation, OperationRequest request) {
        var a = Integer.parseInt(((Property) request.getInputArguments().get(0).getValue()).getValue());
        var b = Integer.parseInt(((Property) request.getInputArguments().get(1).getValue()).getValue());
        if (b == 0) {
            throw new ConflictException("b must not be 0");
        }
        if (a < 0) {
            try {
                if (a == -2) {
                    Thread.sleep(60_000);
                }
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("interrupted", e);
            }
        }
        var sum = new DefaultProperty.Builder().idShort("sum").value(String.valueOf(a + b)).build();
        return new DefaultOperationResult.Builder().success(true)
                .outputArguments(new DefaultOperationVariable.Builder().value(sum).build()).build();
    }

    private AasEndpointHandler handler(AsyncOperations settings) {
        var endpoint = AasEndpoint.builder("/api")
                .submodels(new MemoryProviders.Full("urn:test:", this::add, TestSubmodels.operations()))
                .asyncOperations(settings).build();
        return new AasEndpointHandler(endpoint, new ErrorResponses(Clock.systemUTC(), () -> "corr"));
    }

    private AasEndpointHandler handler() {
        return handler(AsyncOperations.builder().clock(clock).build());
    }

    private static AasResponse send(AasEndpointHandler handler, String method, String path, String body,
                                    Principal principal) {
        var bytes = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
        return handler.handle(AasRequest.builder().method(method).baseUrl(URI.create("http://h"))
                .rawPath(path.startsWith("http://h") ? path.substring("http://h".length()) : path)
                .principal(principal).body(() -> new ByteArrayInputStream(bytes)).build());
    }

    private static String location(AasResponse response) {
        return response.header("Location").orElseThrow();
    }

    /** Polls the status until it redirects; returns the redirect. */
    private static AasResponse awaitFinished(AasEndpointHandler handler, String statusUrl, Principal principal)
            throws InterruptedException {
        var deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            var status = send(handler, "GET", statusUrl, null, principal);
            if (status.status() == 302) {
                return status;
            }
            assertThat(status.status()).isEqualTo(200);
            Thread.sleep(10);
        }
        throw new AssertionError("The operation did not finish");
    }

    @Test
    void runsAsynchronouslyAndRedirectsToTheResult() throws Exception {
        var handler = handler();
        var started = send(handler, "POST", "/api" + OPERATIONS + "Add/invoke-async", fullRequest(2, 3), null);
        assertThat(started.status()).isEqualTo(202);
        assertThat(location(started)).matches("http://h/api/submodels/[^/]+/submodel-elements/Add/operation-status/"
                + "[0-9a-f-]{36}");
        var finished = awaitFinished(handler, location(started), null);
        assertThat(finished.bodyBytes()).isEmpty();
        assertThat(location(finished)).isEqualTo(location(started).replace("operation-status", "operation-results"));
        var result = json(send(handler, "GET", location(finished), null, null));
        assertThat(result.get("executionState").asString()).isEqualTo("Completed");
        assertThat(result.get("outputArguments").get(0).get("value").get("value").asString()).isEqualTo("5");

        var value = send(handler, "POST", "/api" + OPERATIONS + "Calc.Add/invoke-async/$value",
                "{\"inputArguments\":{\"a\":1,\"b\":1}}", null);
        assertThat(value.status()).isEqualTo(202);
        var redirect = awaitFinished(handler, location(value), null);
        assertThat(location(redirect)).endsWith("/$value");
        var valueResult = json(send(handler, "GET", location(redirect), null, null));
        assertThat(valueResult.get("outputArguments").get("sum").asString()).isEqualTo("2");
        assertThat(valueResult.get("executionState").asString()).isEqualTo("Completed");
    }

    /** An element whose idShort is {@code submodel-elements} must not confuse the Locations. */
    @Test
    void locationsOfAnOperationNamedSubmodelElements() throws Exception {
        var submodel = TestSubmodels.operations();
        submodel.getSubmodelElements().get(0).setIdShort("submodel-elements");
        var endpoint = AasEndpoint.builder("/api")
                .submodels(new MemoryProviders.Full("urn:test:", this::add, submodel))
                .asyncOperations(AsyncOperations.builder().clock(clock).build()).build();
        var handler = new AasEndpointHandler(endpoint, new ErrorResponses(Clock.systemUTC(), () -> "corr"));
        var element = "http://h/api" + OPERATIONS + "submodel-elements";

        var started = send(handler, "POST", element + "/invoke-async", fullRequest(2, 3), null);
        assertThat(started.status()).isEqualTo(202);
        assertThat(location(started)).matches(java.util.regex.Pattern.quote(element) + "/operation-status/"
                + "[0-9a-f-]{36}");
        var redirect = awaitFinished(handler, location(started), null);
        assertThat(location(redirect)).isEqualTo(location(started).replace("operation-status", "operation-results"));

        var value = send(handler, "POST", element + "/invoke-async/$value", "{\"inputArguments\":{\"a\":1,\"b\":1}}",
                null);
        assertThat(location(value)).startsWith(element + "/operation-status/");
        assertThat(location(awaitFinished(handler, location(value), null))).startsWith(element
                + "/operation-results/").endsWith("/$value");
    }

    @Test
    void reportsRunningFailedAndTimedOutExecutions() throws Exception {
        var handler = handler();
        var running = send(handler, "POST", "/api" + OPERATIONS + "Add/invoke-async", fullRequest(-1, 3), null);
        var status = send(handler, "GET", location(running), null, null);
        assertThat(status.status()).isEqualTo(200);
        assertThat(json(status).get("executionState").asString()).isIn("Initiated", "Running");
        var early = json(send(handler, "GET", location(running).replace("operation-status", "operation-results"),
                null, null));
        assertThat(early.get("success").asBoolean()).isFalse();
        release.countDown();
        awaitFinished(handler, location(running), null);

        var failed = send(handler, "POST", "/api" + OPERATIONS + "Add/invoke-async", fullRequest(1, 0), null);
        var failedResult = json(send(handler, "GET", location(awaitFinished(handler, location(failed), null)), null,
                null));
        assertThat(failedResult.get("executionState").asString()).isEqualTo("Failed");
        assertThat(failedResult.get("messages").get(0).get("text").asString()).isEqualTo("b must not be 0");

        var blocking = handler(AsyncOperations.builder().clock(clock).defaultTimeout(Duration.ofMillis(100)).build());
        var timedOut = send(blocking, "POST", "/api" + OPERATIONS + "Add/invoke-async/$value",
                "{\"inputArguments\":{\"a\":-2,\"b\":1}}", null);
        var timeoutResult = json(send(blocking, "GET", location(awaitFinished(blocking, location(timedOut), null)),
                null, null));
        assertThat(timeoutResult.get("executionState").asString()).isEqualTo("Timeout");
        assertThat(timeoutResult.get("success").asBoolean()).isFalse();
    }

    @Test
    void handlesAreBoundToOperationAndPrincipalAndExpire() throws Exception {
        var handler = handler();
        Principal alice = () -> "alice";
        var started = send(handler, "POST", "/api" + OPERATIONS + "Add/invoke-async", fullRequest(1, 2), alice);
        var redirect = awaitFinished(handler, location(started), alice);
        assertThat(send(handler, "GET", location(started), null, () -> "bob").status()).isEqualTo(404);
        assertThat(send(handler, "GET", location(started), null, null).status()).isEqualTo(404);
        assertThat(send(handler, "GET", location(started).replace("/Add/", "/Calc.Add/"), null, alice).status())
                .isEqualTo(404);
        assertThat(send(handler, "GET", "/api" + OPERATIONS + "Add/operation-status/unknown", null, alice).status())
                .isEqualTo(404);
        assertThat(send(handler, "GET", "/api" + OPERATIONS + "Temperature/operation-status/x", null, alice)
                .status()).isEqualTo(405);

        clock.now = clock.now.plus(Duration.ofMinutes(10)).plusSeconds(1);
        assertThat(send(handler, "GET", location(redirect), null, alice).status()).isEqualTo(404);
        assertThat(send(handler, "GET", location(started), null, alice).status()).isEqualTo(404);
    }

    @Test
    void refusesNewExecutionsWhenTheStoreIsFull() throws Exception {
        var handler = handler(AsyncOperations.builder().clock(clock).maxOperations(1).build());
        var first = send(handler, "POST", "/api" + OPERATIONS + "Add/invoke-async", fullRequest(-1, 1), null);
        assertThat(first.status()).isEqualTo(202);
        var second = send(handler, "POST", "/api" + OPERATIONS + "Add/invoke-async", fullRequest(1, 1), null);
        assertThat(second.status()).isEqualTo(503);
        assertThat(second.header("Retry-After")).contains("60");
        assertThat(new String(second.bodyBytes(), StandardCharsets.UTF_8)).contains("asynchronous");
        release.countDown();
        awaitFinished(handler, location(first), null);
        clock.now = clock.now.plus(Duration.ofMinutes(11));
        assertThat(send(handler, "POST", "/api" + OPERATIONS + "Add/invoke-async", fullRequest(1, 1), null).status())
                .isEqualTo(202);
    }

    /** A store of another implementation (a map), as an application would share between instances. */
    static final class MapStore implements AsyncExecutionStore {
        final Map<String, AsyncExecution> executions = new ConcurrentHashMap<>();
        final List<ExecutionState> updates = new CopyOnWriteArrayList<>();
        volatile boolean full;

        @Override
        public boolean add(AsyncExecution execution, int maxExecutions) {
            if (full) {
                return false;
            }
            executions.put(execution.handleId(), execution);
            return true;
        }

        @Override
        public Optional<AsyncExecution> find(String handleId) {
            return Optional.ofNullable(executions.get(handleId));
        }

        @Override
        public synchronized boolean update(AsyncExecution execution) {
            var stored = executions.get(execution.handleId());
            if (stored == null || stored.isFinished()) {
                return false;
            }
            executions.put(execution.handleId(), execution);
            updates.add(execution.state());
            return true;
        }

        @Override
        public void remove(String handleId) {
            executions.remove(handleId);
        }
    }

    @Test
    void aSharedStoreLetsAnotherInstanceAnswerStatusAndResult() throws Exception {
        var store = new MapStore();
        var settings = AsyncOperations.builder().clock(clock).store(store).build();
        var running = handler(settings);
        var other = handler(settings);

        var started = send(running, "POST", "/api" + OPERATIONS + "Add/invoke-async", fullRequest(-1, 3), null);
        assertThat(started.status()).isEqualTo(202);
        assertThat(store.executions).hasSize(1);
        var execution = store.executions.values().iterator().next();
        assertThat(execution.submodelId()).isEqualTo("urn:test:sm:operations");
        assertThat(execution.timeoutAt()).isEqualTo(execution.createdAt().plusSeconds(10));
        assertThat(send(other, "GET", location(started), null, null).status()).isEqualTo(200);

        release.countDown();
        var redirect = awaitFinished(other, location(started), null);
        var result = json(send(other, "GET", location(redirect), null, null));
        assertThat(result.get("outputArguments").get(0).get("value").get("value").asString()).isEqualTo("2");
        assertThat(store.updates).containsExactly(ExecutionState.RUNNING, ExecutionState.COMPLETED);
        var finished = store.executions.get(execution.handleId());
        assertThat(finished.expiresAt()).contains(finished.finishedAt().orElseThrow().plus(Duration.ofMinutes(10)));

        store.full = true;
        assertThat(send(other, "POST", "/api" + OPERATIONS + "Add/invoke-async", fullRequest(1, 1), null).status())
                .isEqualTo(503);
    }

    @Test
    void clientTimeoutsOverTheMaximumAre400() {
        var handler = handler(AsyncOperations.builder().clock(clock).defaultTimeout(Duration.ofSeconds(5))
                .maxTimeout(Duration.ofSeconds(9)).build());
        var tooLong = send(handler, "POST", "/api" + OPERATIONS + "Add/invoke-async", fullRequest(1, 1), null);
        assertThat(tooLong.status()).isEqualTo(400);
        assertThat(new String(tooLong.bodyBytes(), StandardCharsets.UTF_8)).contains("clientTimeoutDuration");
        // the synchronous invoke does not enforce the timeout and therefore does not limit it
        assertThat(send(handler, "POST", "/api" + OPERATIONS + "Add/invoke", fullRequest(1, 1), null).status())
                .isEqualTo(200);
    }

    @Test
    void handlesOfOneEndpointAreNotVisibleFromAnotherOneSharingTheStore() throws Exception {
        var store = new MapStore();
        var settings = AsyncOperations.builder().clock(clock).store(store).build();
        var provider = new MemoryProviders.Full("urn:test:", this::add, TestSubmodels.operations());
        var one = new AasEndpointHandler(AasEndpoint.builder("/one/{tenant}").submodels(provider)
                .asyncOperations(settings).build(), new ErrorResponses(Clock.systemUTC(), () -> "corr"));
        var two = new AasEndpointHandler(AasEndpoint.builder("/two").submodels(provider)
                .asyncOperations(settings).build(), new ErrorResponses(Clock.systemUTC(), () -> "corr"));

        var started = send(one, "POST", "/one/a" + OPERATIONS + "Add/invoke-async", fullRequest(1, 2), null);
        var redirect = awaitFinished(one, location(started), null);
        assertThat(store.executions.values().iterator().next().endpoint()).isEqualTo("/one/a");
        var handle = location(started).substring(location(started).lastIndexOf('/') + 1);
        assertThat(send(two, "GET", "/two" + OPERATIONS + "Add/operation-status/" + handle, null, null).status())
                .isEqualTo(404);
        assertThat(send(one, "GET", "/one/b" + OPERATIONS + "Add/operation-status/" + handle, null, null).status())
                .isEqualTo(404);
        assertThat(send(one, "GET", location(redirect), null, null).status()).isEqualTo(200);
    }

    @Test
    void aSaturatedExecutorIsAnsweredWith503() throws Exception {
        var pool = new java.util.concurrent.ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
                new java.util.concurrent.SynchronousQueue<>(), new java.util.concurrent.ThreadPoolExecutor.AbortPolicy());
        try {
            var handler = handler(AsyncOperations.builder().clock(clock).executor(pool).build());
            var first = send(handler, "POST", "/api" + OPERATIONS + "Add/invoke-async", fullRequest(-1, 1), null);
            assertThat(first.status()).isEqualTo(202);
            var second = send(handler, "POST", "/api" + OPERATIONS + "Add/invoke-async", fullRequest(1, 1), null);
            assertThat(second.status()).isEqualTo(503);
            assertThat(second.header("Retry-After")).contains("60");
            release.countDown();
            awaitFinished(handler, location(first), null);
            handler.close();
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void aClosedHandlerStartsNoMoreExecutions() {
        var handler = handler();
        handler.close();
        var refused = send(handler, "POST", "/api" + OPERATIONS + "Add/invoke-async", fullRequest(1, 1), null);
        assertThat(refused.status()).isEqualTo(503);
        assertThat(send(handler, "POST", "/api" + OPERATIONS + "Add/invoke", fullRequest(1, 1), null).status())
                .isEqualTo(200);
    }
}
