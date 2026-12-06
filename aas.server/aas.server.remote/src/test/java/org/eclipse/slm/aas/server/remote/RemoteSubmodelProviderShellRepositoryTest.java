package org.eclipse.slm.aas.server.remote;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultKey;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference;
import org.eclipse.slm.aas.clients.shellregistry.AasRegistryClient;
import org.eclipse.slm.aas.clients.shellrepository.AasRepositoryClient;
import org.eclipse.slm.aas.clients.submodelregistry.SubmodelRegistryClient;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.URI;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.server.remote.RemoteFixtures.descriptor;
import static org.eclipse.slm.aas.server.remote.RemoteFixtures.json;
import static org.eclipse.slm.aas.server.remote.RemoteFixtures.page;
import static org.eclipse.slm.aas.server.remote.RemoteFixtures.submodel;

/**
 * {@link RemoteSubmodelProvider} with a shell repository as second source of submodel ids: the submodels are
 * registered only in the Submodel Registry ({@code /sm-registry}) and referenced by the shell in an AAS Repository
 * ({@code /repo}); the shell descriptor in the AAS Registry ({@code /registry}) has no submodel descriptors.
 */
class RemoteSubmodelProviderShellRepositoryTest {

    private static final String SHELL = "urn:test:shell:1";
    private static final String REMOTE = "urn:test:sm:remote";
    private static final String SELF = "urn:test:sm:self";
    private static final String UNREGISTERED = "urn:test:sm:unregistered";
    private static final String UNTRUSTED = "urn:test:sm:untrusted";
    private static final URI APP = URI.create("http://app.example/api");

    static WireMockServer wireMock;

    private final MutableClock clock = new MutableClock();

    @BeforeAll
    static void start() {
        wireMock = new WireMockServer(options().dynamicPort());
        wireMock.start();
    }

    @AfterAll
    static void stop() {
        wireMock.stop();
    }

    @BeforeEach
    void reset() {
        wireMock.resetAll();
    }

    private static RequestContext ctx(String bearerToken) {
        return RequestContext.builder().apiVersion(ApiVersion.V3_0).externalBaseUrl(APP).bearerToken(bearerToken)
                .build();
    }

    private static String remoteHref(String id) {
        return wireMock.baseUrl() + "/remote/submodels/" + IdEncoder.encode(id);
    }

    private static String referencesPath(String shellId) {
        return "/repo/shells/" + IdEncoder.encode(shellId) + "/submodel-refs";
    }

    private static Reference reference(String submodelId) {
        return new DefaultReference.Builder().type(ReferenceTypes.MODEL_REFERENCE)
                .keys(new DefaultKey.Builder().type(KeyTypes.SUBMODEL).value(submodelId).build()).build();
    }

    private static void stubDescriptor(String id, String href) {
        wireMock.stubFor(get(urlPathEqualTo("/sm-registry/submodel-descriptors/" + IdEncoder.encode(id)))
                .willReturn(okJson(json(descriptor(id, href)))));
    }

    private RemoteSubmodelProvider.Builder provider() {
        return RemoteSubmodelProvider.builder()
                .aasRegistry(AasRegistryClient.builder(wireMock.baseUrl() + "/registry").build())
                .shellRepository(AasRepositoryClient.builder(wireMock.baseUrl() + "/repo").build())
                .submodelRegistry(SubmodelRegistryClient.builder(wireMock.baseUrl() + "/sm-registry").build())
                .clock(clock).trustedHosts("localhost").allowInsecureHttp();
    }

    @Test
    void contributesTheReferencedSubmodelsThatTheSubmodelRegistryDescribesUsably() {
        wireMock.stubFor(get(urlPathEqualTo("/registry/shell-descriptors/" + IdEncoder.encode(SHELL)
                + "/submodel-descriptors")).willReturn(okJson(page())));
        wireMock.stubFor(get(urlPathEqualTo(referencesPath(SHELL))).willReturn(okJson(page(reference(REMOTE),
                reference(SELF), reference(UNREGISTERED), reference(UNTRUSTED)))));
        stubDescriptor(REMOTE, remoteHref(REMOTE));
        stubDescriptor(SELF, APP + "/submodels/" + IdEncoder.encode(SELF));
        stubDescriptor(UNTRUSTED, "http://elsewhere.example/submodels/" + IdEncoder.encode(UNTRUSTED));
        wireMock.stubFor(get(urlPathEqualTo("/sm-registry/submodel-descriptors/" + IdEncoder.encode(UNREGISTERED)))
                .willReturn(aResponse().withStatus(404)));
        wireMock.stubFor(get(urlPathEqualTo("/remote/submodels/" + IdEncoder.encode(REMOTE)))
                .willReturn(okJson(json(submodel(REMOTE)))));
        var remote = provider().build();

        assertThat(remote.submodelIdsOf(SHELL, ctx(null))).containsExactly(REMOTE);
        assertThat(remote.submodelIdsOf(SHELL, ctx(null))).containsExactly(REMOTE);
        wireMock.verify(1, getRequestedFor(urlPathEqualTo(referencesPath(SHELL))));

        assertThat(remote.getSubmodel(REMOTE, ctx("caller-token"))).isPresent();
        wireMock.verify(getRequestedFor(urlPathEqualTo("/remote/submodels/" + IdEncoder.encode(REMOTE)))
                .withHeader("Authorization", equalTo("Bearer caller-token")));

        assertThat(remote.submodelIdsOf("urn:test:shell:unknown", ctx(null))).isEmpty();
        assertThat(provider().shells(id -> false).build().submodelIdsOf(SHELL, ctx(null))).isEmpty();
    }

    @Test
    void keepsTheLastKnownReferencesWhenTheRepositoryFails() {
        wireMock.stubFor(get(urlPathEqualTo("/registry/shell-descriptors/" + IdEncoder.encode(SHELL)
                + "/submodel-descriptors")).willReturn(okJson(page())));
        wireMock.stubFor(get(urlPathEqualTo(referencesPath(SHELL))).willReturn(okJson(page(reference(REMOTE)))));
        stubDescriptor(REMOTE, remoteHref(REMOTE));
        var remote = provider().build();
        assertThat(remote.submodelIdsOf(SHELL, ctx(null))).containsExactly(REMOTE);

        clock.advance(RemoteSubmodelProvider.DEFAULT_CACHE_TTL);
        wireMock.stubFor(get(urlPathEqualTo(referencesPath(SHELL))).willReturn(aResponse().withStatus(503)));

        assertThat(remote.submodelIdsOf(SHELL, ctx(null))).containsExactly(REMOTE);
    }

    /** BaSyx ignores the cursor of submodel-refs and answers every page with the first page and the same cursor. */
    @Test
    void readsTheReferencesOfAServerThatRepeatsTheFirstPage() {
        wireMock.stubFor(get(urlPathEqualTo("/registry/shell-descriptors/" + IdEncoder.encode(SHELL)
                + "/submodel-descriptors")).willReturn(okJson(page())));
        var firstPage = page(reference(REMOTE), reference(SELF)).replace("\"paging_metadata\":{}",
                "\"paging_metadata\":{\"cursor\":\"" + IdEncoder.encode(SELF) + "\"}");
        wireMock.stubFor(get(urlPathEqualTo(referencesPath(SHELL))).willReturn(okJson(firstPage)));
        stubDescriptor(REMOTE, remoteHref(REMOTE));
        stubDescriptor(SELF, APP + "/submodels/" + IdEncoder.encode(SELF));
        var remote = provider().build();

        assertThat(remote.submodelIdsOf(SHELL, ctx(null))).containsExactly(REMOTE);
        wireMock.verify(2, getRequestedFor(urlPathEqualTo(referencesPath(SHELL))));
    }

    @Test
    void needsTheSubmodelRegistryForTheEndpointsOfTheReferences() {
        assertThatThrownBy(() -> RemoteSubmodelProvider.builder()
                .aasRegistry(AasRegistryClient.builder(wireMock.baseUrl() + "/registry").build())
                .shellRepository(AasRepositoryClient.builder(wireMock.baseUrl() + "/repo").build())
                .trustedHosts("localhost").build())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Submodel Registry");
    }
}
