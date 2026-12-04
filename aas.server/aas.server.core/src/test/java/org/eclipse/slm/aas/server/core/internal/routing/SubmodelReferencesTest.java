package org.eclipse.slm.aas.server.core.internal.routing;

import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.ListErrorPolicy;
import org.eclipse.slm.aas.server.core.internal.model.References;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.SubmodelProvider;
import org.eclipse.slm.aas.server.core.testing.TestProviders;
import org.eclipse.slm.aas.server.core.testing.TestShells;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SubmodelReferencesTest {

    private final RequestContext ctx = RequestContext.of(ApiVersion.V3_2);
    private final org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell shell =
            TestShells.shell("urn:aas:1", "Robot", "urn:sm:own", "urn:sm:shared");

    private static List<String> ids(List<Reference> references) {
        return references.stream().map(r -> References.submodelIdOf(r).orElse("?")).toList();
    }

    @Test
    void mergesTheShellsReferencesWithTheContributedIdsInRegistrationOrderWithoutDuplicates() {
        var first = new TestProviders.Contributing(Map.of("urn:aas:1", List.of("urn:sm:a", "urn:sm:shared", "")));
        var second = new TestProviders.Contributing(Map.of("urn:aas:1", List.of("urn:sm:b", "urn:sm:a")));
        var references = new SubmodelReferences(List.of(first, second), ListErrorPolicy.FAIL);

        var merged = references.of(shell, ctx);

        assertThat(ids(merged)).containsExactly("urn:sm:own", "urn:sm:shared", "urn:sm:a", "urn:sm:b");
        assertThat(merged.get(0)).isSameAs(shell.getSubmodels().get(0));
        assertThat(merged.get(2)).isEqualTo(References.ofSubmodel("urn:sm:a"));
        assertThat(ids(references.of(TestShells.shell("urn:aas:2", "Other"), ctx))).isEmpty();
    }

    @Test
    void containsStopsAtTheFirstMatch() {
        var first = new TestProviders.Contributing(Map.of("urn:aas:1", List.of("urn:sm:a")));
        var second = new TestProviders.Contributing(Map.of("urn:aas:1", List.of("urn:sm:b")));
        var references = new SubmodelReferences(List.of(first, second), ListErrorPolicy.FAIL);

        assertThat(references.contains(shell, "urn:sm:own", ctx)).isTrue();
        assertThat(first.askedFor).isEmpty();
        assertThat(references.contains(shell, "urn:sm:a", ctx)).isTrue();
        assertThat(second.askedFor).isEmpty();
        assertThat(references.contains(shell, "urn:sm:b", ctx)).isTrue();
        assertThat(references.contains(shell, "urn:sm:missing", ctx)).isFalse();
    }

    @Test
    void failingContributorsFailTheRequestOrAreSkippedInLists() {
        var failing = new TestProviders.Contributing(Map.of()) {
            @Override
            public List<String> submodelIdsOf(String shellId, RequestContext ctx) {
                throw new IllegalStateException("registry down");
            }
        };
        var working = new TestProviders.Contributing(Map.of("urn:aas:1", List.of("urn:sm:a")));
        List<SubmodelProvider> providers = List.of(failing, working);

        assertThatThrownBy(() -> new SubmodelReferences(providers, ListErrorPolicy.FAIL).ofListed(shell, ctx))
                .hasMessage("registry down");
        assertThat(ids(new SubmodelReferences(providers, ListErrorPolicy.SKIP_AND_LOG).ofListed(shell, ctx)))
                .containsExactly("urn:sm:own", "urn:sm:shared", "urn:sm:a");
    }

    @Test
    void singleResourceReadsAlwaysPropagateAFailingContributor() {
        var failing = new TestProviders.Contributing(Map.of()) {
            @Override
            public List<String> submodelIdsOf(String shellId, RequestContext ctx) {
                throw new IllegalStateException("registry down");
            }
        };
        var working = new TestProviders.Contributing(Map.of("urn:aas:1", List.of("urn:sm:a")));
        List<SubmodelProvider> providers = List.of(failing, working);

        for (var policy : ListErrorPolicy.values()) {
            var references = new SubmodelReferences(providers, policy);
            assertThatThrownBy(() -> references.of(shell, ctx)).as(policy.name()).hasMessage("registry down");
            assertThatThrownBy(() -> references.contains(shell, "urn:sm:a", ctx)).as(policy.name())
                    .hasMessage("registry down");
            // found in the shell itself before any provider is asked
            assertThat(references.contains(shell, "urn:sm:own", ctx)).isTrue();
        }
    }
}
