package org.eclipse.slm.aas.server.core.handler;

import com.fasterxml.jackson.databind.JsonNode;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.Environment;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.endpoint.ListErrorPolicy;
import org.eclipse.slm.aas.server.core.error.ForbiddenException;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.internal.error.ErrorResponses;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.ShellProvider;
import org.eclipse.slm.aas.server.core.testing.TestProviders;
import org.eclipse.slm.aas.server.core.testing.TestShells;
import org.eclipse.slm.aas.server.core.testing.TestSubmodels;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Single-resource reads never drop data: a failing {@code submodelIdsOf} fails them whatever the
 * {@link ListErrorPolicy}; only list endpoints skip the failing provider with SKIP_AND_LOG.
 */
class ShellReadFailuresTest {

    private static final String ROBOT_ID = "urn:test:aas:robot";
    private static final String ROBOT = IdEncoder.encode(ROBOT_ID);
    private static final String FOREIGN = IdEncoder.encode("urn:test:sm:foreign");
    private static final String CONTRIBUTED = IdEncoder.encode("urn:test:sm:contributed");

    private final TestProviders.FixedShells shells =
            new TestProviders.FixedShells(TestShells.shell(ROBOT_ID, "Robot", "urn:test:sm:nameplate"));

    private AasEndpointHandler handler(ListErrorPolicy policy, Supplier<RuntimeException> failure) {
        var failing = new TestProviders.Contributing(Map.of(),
                TestSubmodels.plain("urn:test:sm:foreign", "Foreign", "urn:test:sem:foreign")) {
            @Override
            public List<String> submodelIdsOf(String shellId, RequestContext ctx) {
                throw failure.get();
            }
        };
        var working = new TestProviders.Contributing(Map.of(ROBOT_ID, List.of("urn:test:sm:contributed")),
                TestSubmodels.plain("urn:test:sm:contributed", "Contributed", "urn:test:sem:contributed"));
        var endpoint = AasEndpoint.builder("/api").shells(shells).submodels(failing, working).aasService(ROBOT_ID)
                .listErrors(policy).build();
        return new AasEndpointHandler(endpoint, new ErrorResponses(Clock.systemUTC(), () -> "corr-1"));
    }

    private static AasResponse get(AasEndpointHandler handler, String pathAndQuery) {
        return handler.handle(AasRequest.of("GET", "/api" + pathAndQuery));
    }

    private static JsonNode json(AasResponse response) throws Exception {
        return AasJson.mapper().readTree(response.bodyBytes());
    }

    @Test
    void singleResourceReadsFailEvenWithSkipAndLog() {
        var handler = handler(ListErrorPolicy.SKIP_AND_LOG, () -> new IllegalStateException("registry down"));

        assertThat(get(handler, "/shells/" + ROBOT).status()).isEqualTo(500);
        assertThat(get(handler, "/shells/" + ROBOT + "/$reference").status()).isEqualTo(200);
        assertThat(get(handler, "/shells/" + ROBOT + "/submodel-refs").status()).isEqualTo(500);
        assertThat(get(handler, "/aas").status()).isEqualTo(500);
        assertThat(get(handler, "/aas/submodel-refs").status()).isEqualTo(500);
        // the superpath membership check: the id is not in the shell itself, so the providers are asked
        assertThat(get(handler, "/shells/" + ROBOT + "/submodels/" + CONTRIBUTED).status()).isEqualTo(500);
        assertThat(get(handler, "/aas/submodels/" + CONTRIBUTED).status()).isEqualTo(500);
        assertThat(get(handler, "/serialization?aasIds=" + ROBOT).status()).isEqualTo(500);
    }

    @Test
    void anAasServerExceptionKeepsItsStatusInSingleResourceReads() {
        var handler = handler(ListErrorPolicy.SKIP_AND_LOG, () -> new ForbiddenException("not for you"));

        assertThat(get(handler, "/shells/" + ROBOT).status()).isEqualTo(403);
        assertThat(get(handler, "/shells/" + ROBOT + "/submodels/" + CONTRIBUTED).status()).isEqualTo(403);
        assertThat(get(handler, "/aas/submodel-refs").status()).isEqualTo(403);
    }

    @Test
    void listEndpointsSkipTheFailingProviderWithSkipAndLog() throws Exception {
        var handler = handler(ListErrorPolicy.SKIP_AND_LOG, () -> new IllegalStateException("registry down"));

        var list = get(handler, "/shells");
        assertThat(list.status()).isEqualTo(200);
        assertThat(json(list).get("result").get(0).get("submodels")).hasSize(2);
        assertThat(get(handler, "/shells/$reference").status()).isEqualTo(200);
        var everything = AasJson.mapper().readValue(get(handler, "/serialization").bodyBytes(), Environment.class);
        assertThat(everything.getAssetAdministrationShells().get(0).getSubmodels()).hasSize(2);
    }

    @Test
    void listEndpointsFailWithFail() {
        var handler = handler(ListErrorPolicy.FAIL, () -> new IllegalStateException("registry down"));

        assertThat(get(handler, "/shells").status()).isEqualTo(500);
        assertThat(get(handler, "/shells/" + ROBOT).status()).isEqualTo(500);
        assertThat(get(handler, "/shells/$reference").status()).isEqualTo(200);
    }

    @Test
    void theReferenceOfAShellIsBuiltFromItsOwnId() throws Exception {
        var aliased = new ShellProvider() {
            @Override
            public boolean handles(String shellId) {
                return shellId.startsWith("urn:alias:");
            }

            @Override
            public Optional<AssetAdministrationShell> getShell(String shellId, RequestContext ctx) {
                return Optional.of(TestShells.shell("urn:canonical:" + shellId.substring("urn:alias:".length()),
                        "Aliased"));
            }
        };
        var endpoint = AasEndpoint.builder("/api").shells(aliased).build();
        var handler = new AasEndpointHandler(endpoint, new ErrorResponses(Clock.systemUTC(), () -> "c"));

        var reference = json(get(handler, "/shells/" + IdEncoder.encode("urn:alias:7") + "/$reference"));

        assertThat(reference.get("keys").get(0).get("value").asText()).isEqualTo("urn:canonical:7");
    }

    @Test
    void serializationDeduplicatesRequestedIds() throws Exception {
        var working = AasEndpoint.builder("/api").shells(shells)
                .submodels(new TestProviders.Fixed(TestSubmodels.plain("urn:test:sm:foreign", "Foreign", "urn:sem")))
                .build();
        var plain = new AasEndpointHandler(working, new ErrorResponses(Clock.systemUTC(), () -> "c"));

        var environment = AasJson.mapper().readValue(get(plain, "/serialization?aasIds=" + ROBOT + "&aasIds=" + ROBOT
                + "&submodelIds=" + FOREIGN + "&submodelIds=" + FOREIGN + "&includeConceptDescriptions=false")
                .bodyBytes(), Environment.class);

        assertThat(environment.getAssetAdministrationShells()).hasSize(1);
        assertThat(environment.getSubmodels()).hasSize(1);
    }
}
