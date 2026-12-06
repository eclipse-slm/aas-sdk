package org.eclipse.slm.aas.server.remote;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultFile;
import org.eclipse.slm.aas.clients.core.auth.BearerTokenAuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.shellregistry.AasRegistryClient;
import org.eclipse.slm.aas.clients.submodelregistry.SubmodelRegistryClient;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.error.AasServerException;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Duration;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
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
 * Trust, credentials, loop protection, self-detection, size limits and failure back-off of
 * {@link RemoteSubmodelProvider} against WireMock (registry below {@code /registry}, remote server below
 * {@code /remote}, all on {@code http://localhost:<port>}).
 */
class RemoteSubmodelProviderTrustTest {

    private static final String SHELL = "urn:test:shell:1";
    private static final String REMOTE = "urn:test:sm:remote";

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
        stubShell(remoteHref());
        wireMock.stubFor(get(urlPathEqualTo(remotePath())).willReturn(okJson(json(submodel(REMOTE)))));
    }

    private static String remotePath() {
        return "/remote/submodels/" + IdEncoder.encode(REMOTE);
    }

    private static String remoteHref() {
        return wireMock.baseUrl() + remotePath();
    }

    private static void stubShell(String href) {
        wireMock.stubFor(get(urlPathEqualTo("/registry/shell-descriptors/" + IdEncoder.encode(SHELL)
                + "/submodel-descriptors")).willReturn(okJson(page(descriptor(REMOTE, href)))));
    }

    private RemoteSubmodelProvider.Builder provider() {
        return RemoteSubmodelProvider.builder()
                .aasRegistry(AasRegistryClient.builder(wireMock.baseUrl() + "/registry").build()).clock(clock);
    }

    private static RequestContext ctx(String token) {
        return RequestContext.builder().apiVersion(ApiVersion.V3_0).externalBaseUrl(URI.create("http://app.example"))
                .servicePath("/api").bearerToken(token).build();
    }

    /** Reads the shell (learning the descriptor) and then the submodel. */
    private static void read(RemoteSubmodelProvider remote, RequestContext ctx) {
        assertThat(remote.submodelIdsOf(SHELL, ctx)).containsExactly(REMOTE);
        assertThat(remote.getSubmodel(REMOTE, ctx)).isPresent();
    }

    private static String authorization() {
        var requests = wireMock.findAll(getRequestedFor(urlPathEqualTo(remotePath())));
        var header = requests.getLast().getHeader("Authorization");
        return header;
    }

    @Test
    void needsToKnowWhichHostsItMayCallAndExplicitCredentials() {
        var registry = AasRegistryClient.builder(wireMock.baseUrl()).build();
        assertThatThrownBy(() -> RemoteSubmodelProvider.builder().aasRegistry(registry).build())
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("trustedHosts");
        assertThatThrownBy(() -> RemoteSubmodelProvider.builder().aasRegistry(registry).allowAnyHost()
                .serviceAuth(new BearerTokenAuthRequestInterceptor("a"))
                .anonymousAuth(new BearerTokenAuthRequestInterceptor("b")).build())
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> RemoteSubmodelProvider.builder().clientConfig(new AasClientConfig("http://x",
                new BearerTokenAuthRequestInterceptor("t"), false, null, null, null, null)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("serviceAuth");
        for (var invalid : new String[]{"https://host", "host/path", "host:0", "::1", "*.", ""}) {
            assertThatThrownBy(() -> RemoteSubmodelProvider.builder().trustedHosts(invalid)).as(invalid)
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(RemoteSubmodelProvider.builder().aasRegistry(registry).allowHref(u -> false).build()).isNotNull();
        assertThat(RemoteSubmodelProvider.builder().aasRegistry(registry).trustedHref(u -> false).build()).isNotNull();
    }

    @Test
    void skipsDescriptorsOfHostsThatAreNotAllowed() {
        var remote = provider().trustedHosts("*.example.com", "localhost:1").build();

        assertThat(remote.submodelIdsOf(SHELL, ctx("token"))).isEmpty();
        assertThat(remote.getSubmodel(REMOTE, ctx("token"))).isEmpty();
        wireMock.verify(0, getRequestedFor(urlPathEqualTo(remotePath())));
    }

    @Test
    void forwardsTheCallersTokenOnlyToTrustedHostsOverHttps() {
        // trusted, but plain http: fetched without the token
        read(provider().trustedHosts("LOCALHOST").build(), ctx("caller"));
        assertThat(authorization()).isNull();
        // trusted and http explicitly allowed
        read(provider().trustedHosts("localhost:" + wireMock.port()).allowInsecureHttp().build(), ctx("caller"));
        assertThat(authorization()).isEqualTo("Bearer caller");
        // allowed by allowHref or allowAnyHost, but not trusted: never with credentials
        read(provider().allowHref(u -> u.getHost().equals("localhost")).allowInsecureHttp().build(), ctx("caller"));
        assertThat(authorization()).isNull();
        read(provider().allowAnyHost().allowInsecureHttp().serviceAuth(new BearerTokenAuthRequestInterceptor("svc"))
                .build(), ctx("caller"));
        assertThat(authorization()).isNull();
        // unless explicitly wanted
        read(provider().allowAnyHost().allowInsecureHttp().forwardCredentialsToAnyHost().build(), ctx("caller"));
        assertThat(authorization()).isEqualTo("Bearer caller");
    }

    @Test
    void trustsTheUrlsThatTrustedHrefAccepts() {
        // accepted: fetched and, over https or with allowInsecureHttp, with the caller's token
        read(provider().trustedHref(u -> u.getPort() == wireMock.port()).allowInsecureHttp().build(), ctx("caller"));
        assertThat(authorization()).isEqualTo("Bearer caller");
        read(provider().trustedHref(u -> u.getPort() == wireMock.port()).build(), ctx("caller"));
        assertThat(authorization()).isNull();

        // not accepted and not otherwise allowed: skipped
        wireMock.resetRequests();
        var remote = provider().trustedHref(u -> false).allowInsecureHttp().build();
        assertThat(remote.submodelIdsOf(SHELL, ctx("caller"))).isEmpty();
        wireMock.verify(0, getRequestedFor(urlPathEqualTo(remotePath())));

        // the predicate is checked per URL: the same host on another path is not trusted
        var otherPath = provider().trustedHref(u -> u.getPath().startsWith("/other/")).allowAnyHost()
                .allowInsecureHttp().build();
        read(otherPath, ctx("caller"));
        assertThat(authorization()).isNull();
    }

    @Test
    void usesFixedCredentialsOnlyAsConfigured() {
        // default: an anonymous caller is passed on anonymously
        read(provider().trustedHosts("localhost").allowInsecureHttp().build(), ctx(null));
        assertThat(authorization()).isNull();
        // anonymousAuth: for callers without token only
        var anonymous = provider().trustedHosts("localhost").allowInsecureHttp()
                .anonymousAuth(new BearerTokenAuthRequestInterceptor("anon")).build();
        read(anonymous, ctx(null));
        assertThat(authorization()).isEqualTo("Bearer anon");
        read(anonymous, ctx("caller"));
        assertThat(authorization()).isEqualTo("Bearer caller");
        // serviceAuth: for everyone
        read(provider().trustedHosts("localhost").allowInsecureHttp()
                .serviceAuth(new BearerTokenAuthRequestInterceptor("svc")).build(), ctx("caller"));
        assertThat(authorization()).isEqualTo("Bearer svc");
    }

    @Test
    void mapsARemote401ByTheCredentialsMeantForTheCall() {
        wireMock.stubFor(get(urlPathEqualTo(remotePath())).willReturn(aResponse().withStatus(401)));
        var forwarding = provider().trustedHosts("localhost").allowInsecureHttp().build();
        forwarding.submodelIdsOf(SHELL, ctx(null));
        assertThatThrownBy(() -> forwarding.getSubmodel(REMOTE, ctx("caller")))
                .isInstanceOfSatisfying(AasServerException.class, e -> assertThat(e.status()).isEqualTo(403));
        assertThatThrownBy(() -> forwarding.getSubmodel(REMOTE, ctx(null)))
                .isInstanceOfSatisfying(AasServerException.class, e -> assertThat(e.status()).isEqualTo(401));
        var service = provider().trustedHosts("localhost").allowInsecureHttp()
                .serviceAuth(new BearerTokenAuthRequestInterceptor("svc")).build();
        service.submodelIdsOf(SHELL, ctx(null));
        assertThatThrownBy(() -> service.getSubmodel(REMOTE, ctx("caller")))
                .isInstanceOfSatisfying(AasServerException.class, e -> assertThat(e.status()).isEqualTo(502));
    }

    @Test
    void marksItsCallsAndDoesNotResolveRemotelyForCallsThatCarryTheMark() {
        var remote = provider().trustedHosts("localhost").build();
        read(remote, ctx(null));
        wireMock.verify(getRequestedFor(urlPathEqualTo(remotePath()))
                .withHeader(RemoteSubmodelProvider.HOP_HEADER, equalTo("1")));

        wireMock.resetRequests();
        var hop = RequestContext.builder().apiVersion(ApiVersion.V3_0).header("x-aas-remote-hop", "1").build();
        var fresh = provider().trustedHosts("localhost").build();
        assertThat(fresh.submodelIdsOf(SHELL, hop)).isEmpty();
        assertThat(remote.getSubmodel(REMOTE, hop)).isEmpty();
        assertThat(remote.getSubmodelElement(REMOTE, IdShortPath.parse("Nameplate"), hop)).isEmpty();
        wireMock.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void recognisesItsOwnUrlsUnderOtherNamesButNotOtherServicesOnTheSameHost() {
        var remote = provider().allowAnyHost().selfUrls(URI.create("http://internal-name:8080/")).build();
        var own = new String[]{"http://APP.example:80/api/submodels/eA", "http://internal-name:8080/api/shells/x"
                + "/submodels/eA", "http://internal-name:8080/api/aas/submodels/eA"};
        for (var href : own) {
            stubShell(href);
            assertThat(provider().allowAnyHost().selfUrls(URI.create("http://internal-name:8080/")).build()
                    .submodelIdsOf(SHELL, ctx(null))).as(href).isEmpty();
        }
        // an endpoint at the host root does not claim the other services of the host
        var root = RequestContext.builder().apiVersion(ApiVersion.V3_0)
                .externalBaseUrl(URI.create("http://app.example")).build();
        stubShell("http://app.example/other-service/submodels/eA");
        assertThat(remote.submodelIdsOf(SHELL, root)).containsExactly(REMOTE);
        stubShell("http://app.example/submodels/eA");
        assertThat(provider().allowAnyHost().build().submodelIdsOf(SHELL, root)).isEmpty();
        assertThatThrownBy(() -> RemoteSubmodelProvider.builder().selfUrls(URI.create("/relative")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void refusesRemoteBodiesAboveTheLimits() {
        wireMock.stubFor(get(urlPathEqualTo(remotePath() + "/submodel-elements/Manual"))
                .willReturn(okJson(json(new DefaultFile.Builder().idShort("Manual").contentType("text/plain")
                        .value("/manual.txt").build()))));
        wireMock.stubFor(get(urlPathEqualTo(remotePath() + "/submodel-elements/Manual/attachment"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "text/plain")
                        .withBody("x".repeat(2_000))));
        var remote = provider().trustedHosts("localhost").maxSubmodelSize(100).maxAttachmentSize(1_000).build();
        remote.submodelIdsOf(SHELL, ctx(null));
        assertThatThrownBy(() -> remote.getSubmodel(REMOTE, ctx(null)))
                .isInstanceOfSatisfying(AasServerException.class, e -> assertThat(e.status()).isEqualTo(502));
        var file = new DefaultFile.Builder().idShort("Manual").build();
        assertThatThrownBy(() -> remote.getAttachment(REMOTE, IdShortPath.parse("Manual"), file, ctx(null)))
                .isInstanceOfSatisfying(AasServerException.class, e -> assertThat(e.status()).isEqualTo(502));
        var generous = provider().trustedHosts("localhost").maxAttachmentSize(2_000).build();
        generous.submodelIdsOf(SHELL, ctx(null));
        assertThat(generous.getAttachment(REMOTE, IdShortPath.parse("Manual"), file, ctx(null)))
                .hasValueSatisfying(a -> assertThat(a.content()).hasSize(2_000));
        assertThatThrownBy(() -> generous.getAttachment(REMOTE, IdShortPath.parse("Name With Space"), file,
                ctx(null))).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> provider().maxSubmodelSize(0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void remembersRegistryFailuresForTheBackOff() {
        wireMock.stubFor(get(urlPathEqualTo("/registry/shell-descriptors/" + IdEncoder.encode(SHELL)
                + "/submodel-descriptors")).willReturn(aResponse().withStatus(503)));
        var remote = provider().trustedHosts("localhost").failureBackoff(Duration.ofSeconds(5)).build();
        var registryCalls = getRequestedFor(urlPathEqualTo("/registry/shell-descriptors/" + IdEncoder.encode(SHELL)
                + "/submodel-descriptors"));

        assertThat(remote.submodelIdsOf(SHELL, ctx(null))).isEmpty();
        assertThat(remote.submodelIdsOf(SHELL, ctx(null))).isEmpty();
        wireMock.verify(1, registryCalls);
        clock.advance(Duration.ofSeconds(5));
        remote.submodelIdsOf(SHELL, ctx(null));
        wireMock.verify(2, registryCalls);

        // the back-off does not depend on the descriptor cache
        wireMock.resetRequests();
        var uncached = provider().trustedHosts("localhost").cacheTtl(Duration.ZERO)
                .failureBackoff(Duration.ofSeconds(5)).build();
        uncached.submodelIdsOf(SHELL, ctx(null));
        uncached.submodelIdsOf(SHELL, ctx(null));
        wireMock.verify(1, registryCalls);
    }

    @Test
    void followsNoRedirectOfATrustedHostWithOrWithoutCredentials() {
        wireMock.stubFor(get(urlPathEqualTo(remotePath())).willReturn(aResponse().withStatus(302)
                .withHeader("Location", "http://127.0.0.1:" + wireMock.port() + "/evil")));
        wireMock.stubFor(get(urlPathEqualTo("/evil")).willReturn(okJson(json(submodel(REMOTE)))));
        var remote = provider().trustedHosts("localhost").allowInsecureHttp().build();
        remote.submodelIdsOf(SHELL, ctx(null));

        for (var token : new String[]{null, "caller"}) {
            assertThatThrownBy(() -> remote.getSubmodel(REMOTE, ctx(token))).as(String.valueOf(token))
                    .isInstanceOfSatisfying(AasServerException.class, e -> {
                        assertThat(e.status()).isEqualTo(502);
                        assertThat(e.getMessage()).doesNotContain("127.0.0.1").doesNotContain("/evil");
                    });
        }
        wireMock.verify(2, getRequestedFor(urlPathEqualTo(remotePath())));
        wireMock.verify(0, getRequestedFor(urlPathEqualTo("/evil")));
    }

    @Test
    void aRemote401IsA502WhenTheCredentialsWereWithheld() {
        wireMock.stubFor(get(urlPathEqualTo(remotePath())).willReturn(aResponse().withStatus(401)));
        // trusted, but plain http: the caller's token and the fixed credentials are withheld
        var forwarding = provider().trustedHosts("localhost").build();
        forwarding.submodelIdsOf(SHELL, ctx(null));
        assertThatThrownBy(() -> forwarding.getSubmodel(REMOTE, ctx("caller")))
                .isInstanceOfSatisfying(AasServerException.class, e -> assertThat(e.status()).isEqualTo(502));
        assertThatThrownBy(() -> forwarding.getSubmodel(REMOTE, ctx(null)))
                .isInstanceOfSatisfying(AasServerException.class, e -> assertThat(e.status()).isEqualTo(401));
        var service = provider().trustedHosts("localhost").serviceAuth(new BearerTokenAuthRequestInterceptor("svc"))
                .build();
        service.submodelIdsOf(SHELL, ctx(null));
        assertThatThrownBy(() -> service.getSubmodel(REMOTE, ctx(null)))
                .isInstanceOfSatisfying(AasServerException.class, e -> assertThat(e.status()).isEqualTo(502));
        assertThat(authorization()).isNull();
    }

    @Test
    void fallsBackToTheLearntDescriptorWhenTheSubmodelRegistryFailsOrHasAnUnusableOne() {
        var smRegistry = "/sm-registry/submodel-descriptors/" + IdEncoder.encode(REMOTE);
        wireMock.stubFor(get(urlPathEqualTo(smRegistry)).willReturn(aResponse().withStatus(503)));
        var remote = provider().trustedHosts("localhost")
                .submodelRegistry(SubmodelRegistryClient.builder(wireMock.baseUrl() + "/sm-registry").build())
                .build();
        // nothing learnt yet: the failure is a 500
        assertThatThrownBy(() -> remote.getSubmodel(REMOTE, ctx(null))).isInstanceOf(RemoteAccessException.class);
        // failure remembered: no second registry call within the back-off
        assertThatThrownBy(() -> remote.getSubmodel(REMOTE, ctx(null))).isInstanceOf(RemoteAccessException.class);
        wireMock.verify(1, getRequestedFor(urlPathEqualTo(smRegistry)));
        // learnt from the AAS Registry: used despite the failure
        read(remote, ctx(null));

        // the Submodel Registry's descriptor points at a host that is not allowed: the learnt one is used
        wireMock.stubFor(get(urlPathEqualTo(smRegistry)).willReturn(okJson(json(descriptor(REMOTE,
                "https://elsewhere.example/submodels/eA")))));
        var other = provider().trustedHosts("localhost")
                .submodelRegistry(SubmodelRegistryClient.builder(wireMock.baseUrl() + "/sm-registry").build())
                .build();
        other.submodelIdsOf(SHELL, ctx(null));
        assertThat(other.getSubmodel(REMOTE, ctx(null))).isPresent();
    }
}
