package org.eclipse.slm.aas.server.core.internal.routing;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSpecificAssetId;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.ListErrorPolicy;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.provider.ConceptDescriptionFilter;
import org.eclipse.slm.aas.server.core.provider.FilterParameter;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.ShellFilter;
import org.eclipse.slm.aas.server.core.testing.TestProviders;
import org.eclipse.slm.aas.server.core.testing.TestShells;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ShellAndConceptDescriptionListerTest {

    private final RequestContext ctx = RequestContext.of(ApiVersion.V3_2);

    private static List<String> shellIds(Page<AssetAdministrationShell> page) {
        return page.items().stream().map(AssetAdministrationShell::getId).toList();
    }

    @Test
    void shellsArePagedAcrossProvidersSortedByIdWithAnOpaqueCursor() {
        var first = new TestProviders.FixedShells(TestShells.shell("urn:aas:b", "B"), TestShells.shell("urn:aas:a", "A"));
        var second = new TestProviders.FixedShells(TestShells.shell("urn:aas:c", "C"));
        var lister = new ShellLister(List.of(first, second), ListErrorPolicy.FAIL);

        var page1 = lister.list(ShellFilter.none(), PageRequest.of(2), ctx);
        var page2 = lister.list(ShellFilter.none(), new PageRequest(2, page1.nextCursor().orElseThrow()), ctx);

        assertThat(shellIds(page1)).containsExactly("urn:aas:a", "urn:aas:b");
        assertThat(shellIds(page2)).containsExactly("urn:aas:c");
        assertThat(page2.nextCursor()).isEmpty();
        assertThat(shellIds(lister.list(ShellFilter.none(), PageRequest.unpaged(), ctx)))
                .containsExactly("urn:aas:a", "urn:aas:b", "urn:aas:c");
        var foreign = new SubmodelLister(List.of(new TestProviders.Fixed()), ListErrorPolicy.FAIL);
        assertThatThrownBy(() -> foreign.list(org.eclipse.slm.aas.server.core.provider.SubmodelFilter.none(),
                new PageRequest(2, page1.nextCursor().orElseThrow()), ctx)).isInstanceOf(BadRequestException.class);
    }

    @Test
    void theSdkAppliesTheShellFiltersAProviderDoesNotDeclare() {
        var all = new TestProviders.FixedShells(TestShells.shell("urn:aas:a", "A"), TestShells.shell("urn:aas:b", "B"));
        var claimsAssetIds = new TestProviders.FixedShells(TestShells.shell("urn:aas:c", "C")) {
            @Override
            public Set<FilterParameter> supportedFilters() {
                return Set.of(FilterParameter.ASSET_IDS);
            }
        };
        var lister = new ShellLister(List.of(all, claimsAssetIds), ListErrorPolicy.FAIL);
        var serialOfB = new DefaultSpecificAssetId.Builder().name("serial").value("B-sn").build();

        assertThat(shellIds(lister.list(ShellFilter.none().withAssetIds(List.of(serialOfB)), PageRequest.unpaged(),
                ctx))).containsExactly("urn:aas:b", "urn:aas:c");
        assertThat(shellIds(lister.list(ShellFilter.none().withIdShort("C"), PageRequest.unpaged(), ctx)))
                .containsExactly("urn:aas:c");
    }

    @Test
    void conceptDescriptionsAreFilteredAndPagedLikeTheOtherLists() {
        var provider = new TestProviders.FixedConceptDescriptions(
                TestShells.conceptDescription("urn:cd:2", "Pressure", "0173-1#02-BBB#001"),
                TestShells.conceptDescription("urn:cd:1", "Temperature", "0173-1#02-AAA#001"),
                TestShells.conceptDescription("urn:cd:3", "Plain", null));
        var lister = new ConceptDescriptionLister(List.of(provider), ListErrorPolicy.FAIL);

        var page = lister.list(ConceptDescriptionFilter.none(), PageRequest.of(2), ctx);
        assertThat(page.items()).extracting(ConceptDescription::getId).containsExactly("urn:cd:1", "urn:cd:2");
        assertThat(lister.list(ConceptDescriptionFilter.none(), new PageRequest(2, page.nextCursor().orElseThrow()),
                ctx).items()).extracting(ConceptDescription::getId).containsExactly("urn:cd:3");
        assertThat(lister.list(ConceptDescriptionFilter.none().withIsCaseOf(TestShells.globalReference(
                "0173-1#02-AAA#001")), PageRequest.unpaged(), ctx).items())
                .extracting(ConceptDescription::getId).containsExactly("urn:cd:1");
        assertThat(lister.list(ConceptDescriptionFilter.none().withDataSpecificationRef(TestShells.globalReference(
                TestShells.IEC61360)), PageRequest.unpaged(), ctx).items()).hasSize(2);
    }

    /** One provider class that is both a shell and a concept description provider, so it can sit in both lists. */
    private static final class Both implements org.eclipse.slm.aas.server.core.provider.ShellProvider,
            org.eclipse.slm.aas.server.core.provider.ConceptDescriptionProvider {

        @Override
        public Set<FilterParameter> supportedFilters() {
            return Set.of();
        }

        @Override
        public boolean handles(String id) {
            return false;
        }

        @Override
        public java.util.Optional<AssetAdministrationShell> getShell(String shellId, RequestContext ctx) {
            return java.util.Optional.empty();
        }

        @Override
        public java.util.Optional<ConceptDescription> getConceptDescription(String id, RequestContext ctx) {
            return java.util.Optional.empty();
        }

        @Override
        public Page<AssetAdministrationShell> listShells(ShellFilter filter, PageRequest page, RequestContext ctx) {
            return new Page<>(List.of(TestShells.shell("urn:aas:a", "A"), TestShells.shell("urn:aas:b", "B")),
                    java.util.Optional.empty());
        }

        @Override
        public Page<ConceptDescription> listConceptDescriptions(ConceptDescriptionFilter filter, PageRequest page,
                                                                RequestContext ctx) {
            return new Page<>(List.of(TestShells.conceptDescription("urn:cd:1", "One", null),
                    TestShells.conceptDescription("urn:cd:2", "Two", null)), java.util.Optional.empty());
        }
    }

    @Test
    void aCursorOfOneListIsABadRequestOnAnotherListEvenForTheSameProviderClassAtTheSamePosition() {
        var shells = new ShellLister(List.of(new Both()), ListErrorPolicy.FAIL);
        var conceptDescriptions = new ConceptDescriptionLister(List.of(new Both()), ListErrorPolicy.FAIL);
        var shellCursor = shells.list(ShellFilter.none(), PageRequest.of(1), ctx).nextCursor().orElseThrow();
        var cdCursor = conceptDescriptions.list(ConceptDescriptionFilter.none(), PageRequest.of(1), ctx)
                .nextCursor().orElseThrow();

        assertThatThrownBy(() -> conceptDescriptions.list(ConceptDescriptionFilter.none(),
                new PageRequest(1, shellCursor), ctx)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> shells.list(ShellFilter.none(), new PageRequest(1, cdCursor), ctx))
                .isInstanceOf(BadRequestException.class);
        assertThat(shellIds(shells.list(ShellFilter.none(), new PageRequest(1, shellCursor), ctx)))
                .containsExactly("urn:aas:b");
    }

    @Test
    void failingShellProvidersFailTheListOrAreSkipped() {
        var failing = new TestProviders.FixedShells() {
            @Override
            public Page<AssetAdministrationShell> listShells(ShellFilter filter, PageRequest page, RequestContext ctx) {
                throw new IllegalStateException("down");
            }
        };
        var working = new TestProviders.FixedShells(TestShells.shell("urn:aas:a", "A"));

        assertThatThrownBy(() -> new ShellLister(List.of(failing, working), ListErrorPolicy.FAIL)
                .list(ShellFilter.none(), PageRequest.unpaged(), ctx)).hasMessage("down");
        assertThat(shellIds(new ShellLister(List.of(failing, working), ListErrorPolicy.SKIP_AND_LOG)
                .list(ShellFilter.none(), PageRequest.unpaged(), ctx))).containsExactly("urn:aas:a");
    }
}
