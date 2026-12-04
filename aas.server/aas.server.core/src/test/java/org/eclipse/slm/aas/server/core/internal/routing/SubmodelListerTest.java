package org.eclipse.slm.aas.server.core.internal.routing;

import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.ListErrorPolicy;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.error.ForbiddenException;
import org.eclipse.slm.aas.server.core.provider.FilterParameter;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.SubmodelFilter;
import org.eclipse.slm.aas.server.core.provider.SubmodelProvider;
import org.eclipse.slm.aas.server.core.testing.TestProviders;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.server.core.testing.TestSubmodels.plain;

class SubmodelListerTest {

    private final RequestContext ctx = RequestContext.of(ApiVersion.V3_2);

    private static List<String> ids(Page<Submodel> page) {
        return page.items().stream().map(Submodel::getId).toList();
    }

    /** Follows the cursors with the given limit and returns the ids page by page. */
    private static List<List<String>> allPages(SubmodelLister lister, SubmodelFilter filter, Integer limit,
                                               RequestContext ctx) {
        var pages = new ArrayList<List<String>>();
        String cursor = null;
        do {
            var page = lister.list(filter, new PageRequest(limit, cursor), ctx);
            pages.add(ids(page));
            cursor = page.nextCursor().orElse(null);
        } while (cursor != null && pages.size() < 20);
        return pages;
    }

    @Test
    void withoutLimitAllProvidersAreMergedInOrderAndNonPagingProvidersSortedById() {
        var first = new TestProviders.Fixed(plain("urn:b", "B", null), plain("urn:a", "A", null));
        var second = new TestProviders.Fixed(plain("urn:c", "C", null));
        var lister = new SubmodelLister(List.of(first, second), ListErrorPolicy.FAIL);

        var page = lister.list(SubmodelFilter.none(), PageRequest.unpaged(), ctx);

        assertThat(ids(page)).containsExactly("urn:a", "urn:b", "urn:c");
        assertThat(page.nextCursor()).isEmpty();
        assertThat(first.listRequests).containsExactly(PageRequest.unpaged());
    }

    @Test
    void sdkPagesProvidersWithoutNativePagingAcrossProviderBoundaries() {
        var first = new TestProviders.Fixed(plain("urn:c", "C", null), plain("urn:a", "A", null),
                plain("urn:b", "B", null));
        var second = new TestProviders.Fixed(plain("urn:d", "D", null), plain("urn:e", "E", null));
        var lister = new SubmodelLister(List.of(first, second), ListErrorPolicy.FAIL);

        assertThat(allPages(lister, SubmodelFilter.none(), 2, ctx)).containsExactly(
                List.of("urn:a", "urn:b"), List.of("urn:c", "urn:d"), List.of("urn:e"));
    }

    @Test
    void nativePagesArePassedThroughAndNeverPagedAgain() {
        var paging = new TestProviders.Paging(plain("urn:p1", "P1", null), plain("urn:p2", "P2", null),
                plain("urn:p3", "P3", null));
        var fixed = new TestProviders.Fixed(plain("urn:z", "Z", null));
        var lister = new SubmodelLister(List.of(paging, fixed), ListErrorPolicy.FAIL);

        assertThat(allPages(lister, SubmodelFilter.none(), 2, ctx)).containsExactly(
                List.of("urn:p1", "urn:p2"), List.of("urn:p3", "urn:z"));
        assertThat(paging.listRequests).containsExactly(new PageRequest(2, null), new PageRequest(2, "2"));
        assertThat(fixed.listRequests).containsExactly(new PageRequest(1, null));
    }

    @Test
    void aProviderThatIgnoresTheLimitWhileReturningACursorIsAnError() {
        SubmodelProvider broken = new TestProviders.Paging(plain("urn:p1", "P1", null)) {
            @Override
            public Page<Submodel> listSubmodels(SubmodelFilter filter, PageRequest page, RequestContext ctx) {
                return new Page<>(List.of(plain("urn:1", "1", null), plain("urn:2", "2", null)),
                        java.util.Optional.of("next"));
            }
        };
        var lister = new SubmodelLister(List.of(broken), ListErrorPolicy.FAIL);

        assertThatThrownBy(() -> lister.list(SubmodelFilter.none(), PageRequest.of(1), ctx))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("limit 1");
    }

    @Test
    void sdkAppliesOnlyTheFiltersAProviderDoesNotSupport() {
        var supportsIdShort = new TestProviders.Fixed(Set.of(FilterParameter.ID_SHORT),
                plain("urn:a", "Same", "urn:sem:1"), plain("urn:b", "Other", "urn:sem:1"));
        var supportsNothing = new TestProviders.Fixed(plain("urn:c", "Same", "urn:sem:1"),
                plain("urn:d", "Same", "urn:sem:2"));
        var lister = new SubmodelLister(List.of(supportsIdShort, supportsNothing), ListErrorPolicy.FAIL);

        var page = lister.list(SubmodelFilter.builder().semanticId("urn:sem:1").idShort("Same").build(), PageRequest.unpaged(), ctx);

        assertThat(ids(page)).containsExactly("urn:a", "urn:c");
    }

    @Test
    void failingProviderFailsTheListOrIsSkipped() {
        var failure = new ForbiddenException("no access");
        var ok = new TestProviders.Fixed(plain("urn:a", "A", null));
        var providers = List.<SubmodelProvider>of(new TestProviders.Failing(failure), ok);

        assertThatThrownBy(() -> new SubmodelLister(providers, ListErrorPolicy.FAIL)
                .list(SubmodelFilter.none(), PageRequest.unpaged(), ctx)).isSameAs(failure);
        assertThat(ids(new SubmodelLister(providers, ListErrorPolicy.SKIP_AND_LOG)
                .list(SubmodelFilter.none(), PageRequest.unpaged(), ctx))).containsExactly("urn:a");
    }

    @Test
    void invalidCursorIsABadRequest() {
        var lister = new SubmodelLister(List.of(new TestProviders.Fixed()), ListErrorPolicy.FAIL);

        assertThatThrownBy(() -> lister.list(SubmodelFilter.none(), new PageRequest(1, "garbage!"), ctx))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> lister.list(SubmodelFilter.none(),
                new PageRequest(1, CompositeCursor.start(CompositeCursor.SUBMODELS, 5, CompositeCursor.END_FINGERPRINT).encode()), ctx)).isInstanceOf(BadRequestException.class);
    }

    @Test
    void aCursorOfAnotherProviderListIsABadRequest() {
        var paging = new TestProviders.Paging(plain("urn:p1", "P1", null), plain("urn:p2", "P2", null),
                plain("urn:p3", "P3", null));
        var cursor = new SubmodelLister(List.of(paging), ListErrorPolicy.FAIL)
                .list(SubmodelFilter.none(), PageRequest.of(1), ctx).nextCursor().orElseThrow();
        var otherProviders = new SubmodelLister(List.of(new TestProviders.Fixed(plain("urn:a", "A", null))),
                ListErrorPolicy.FAIL);

        assertThatThrownBy(() -> otherProviders.list(SubmodelFilter.none(), new PageRequest(1, cursor), ctx))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("Invalid cursor");
        assertThat(ids(new SubmodelLister(List.of(paging), ListErrorPolicy.FAIL)
                .list(SubmodelFilter.none(), new PageRequest(1, cursor), ctx))).containsExactly("urn:p2");
    }

    @Test
    void anInnerCursorThatTheProviderCannotParseIsABadRequestEvenWhenFailingProvidersAreSkipped() {
        var paging = new TestProviders.Paging(plain("urn:p1", "P1", null), plain("urn:p2", "P2", null));
        var forged = new CompositeCursor(CompositeCursor.SUBMODELS, 0, CompositeCursor.fingerprint(paging), CompositeCursor.Kind.NATIVE,
                "not-a-number").encode();

        for (var policy : ListErrorPolicy.values()) {
            assertThatThrownBy(() -> new SubmodelLister(List.of(paging), policy)
                    .list(SubmodelFilter.none(), new PageRequest(1, forged), ctx))
                    .as(policy.name()).isInstanceOf(BadRequestException.class);
        }
        var rejecting = new TestProviders.Paging(plain("urn:p1", "P1", null)) {
            @Override
            public Page<Submodel> listSubmodels(SubmodelFilter filter, PageRequest page, RequestContext ctx) {
                throw new BadRequestException("expired cursor");
            }
        };
        var forgedForRejecting = new CompositeCursor(CompositeCursor.SUBMODELS, 0, CompositeCursor.fingerprint(rejecting),
                CompositeCursor.Kind.NATIVE, "1").encode();
        assertThatThrownBy(() -> new SubmodelLister(List.of(rejecting), ListErrorPolicy.SKIP_AND_LOG)
                .list(SubmodelFilter.none(), new PageRequest(1, forgedForRejecting), ctx))
                .isInstanceOf(BadRequestException.class).hasMessage("expired cursor");
    }

    @Test
    void submodelsWithoutIdAreLeftOutAlsoAtPageBoundaries() {
        var nullId = new org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodel.Builder().idShort("NoId").build();
        var sdkPaged = new TestProviders.Fixed(plain("urn:a", "A", null), plain("urn:b", "B", null)) {
            @Override
            public Page<Submodel> listSubmodels(SubmodelFilter filter, PageRequest page, RequestContext ctx) {
                return new Page<>(List.of(plain("urn:b", "B", null), nullId, plain("urn:a", "A", null)),
                        java.util.Optional.empty());
            }
        };
        var nativePaged = new TestProviders.Paging(plain("urn:p1", "P1", null), nullId, plain("urn:p3", "P3", null));
        var lister = new SubmodelLister(List.of(sdkPaged, nativePaged), ListErrorPolicy.FAIL);

        assertThat(allPages(lister, SubmodelFilter.none(), 1, ctx).stream().flatMap(List::stream).toList())
                .containsExactly("urn:a", "urn:b", "urn:p1", "urn:p3");
        assertThat(ids(lister.list(SubmodelFilter.none(), PageRequest.unpaged(), ctx)))
                .doesNotContainNull().hasSize(4);
    }
}
