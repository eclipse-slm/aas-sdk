package org.eclipse.slm.aas.server.core.internal.routing;

import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.server.core.endpoint.ListErrorPolicy;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.provider.FilterParameter;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.SubmodelFilter;
import org.eclipse.slm.aas.server.core.provider.SubmodelProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Builds one page of {@code GET /submodels} from all submodel providers, in registration order, with an opaque
 * {@link CompositeCursor}.
 *
 * <ul>
 *   <li>A provider that returns a cursor pages natively: its page is taken as is (filtered, never sliced) and its
 *   cursor is passed back to it for the next page. It must not return more than the requested limit.</li>
 *   <li>A provider that returns no cursor is complete: its submodels are sorted by id and the SDK pages them, the
 *   cursor remembering the last id. On the next request the provider is asked again and the SDK continues after
 *   that id.</li>
 *   <li>A page may end at a provider boundary and be shorter than the limit; a full page whose last provider is
 *   exhausted still carries a cursor to the next provider (which may lead to an empty last page).</li>
 *   <li>Filters a provider does not declare in {@link SubmodelProvider#supportedFilters()} are applied here.</li>
 *   <li>A failing provider fails the list ({@link ListErrorPolicy#FAIL}) or is left out with a warning
 *   ({@link ListErrorPolicy#SKIP_AND_LOG}).</li>
 * </ul>
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class SubmodelLister {

    private static final Logger LOG = LoggerFactory.getLogger(SubmodelLister.class);
    private static final Comparator<Submodel> BY_ID =
            Comparator.comparing(Submodel::getId, Comparator.nullsFirst(Comparator.naturalOrder()));

    private final List<SubmodelProvider> providers;
    private final ListErrorPolicy errorPolicy;

    public SubmodelLister(List<SubmodelProvider> providers, ListErrorPolicy errorPolicy) {
        this.providers = List.copyOf(providers);
        this.errorPolicy = Objects.requireNonNull(errorPolicy, "errorPolicy");
    }

    /**
     * @param filter  the filters of the request
     * @param request {@code limit} ({@code null}: everything) and the composite cursor of a previous page
     * @param ctx     the request context
     * @throws BadRequestException if the cursor is invalid
     */
    public Page<Submodel> list(SubmodelFilter filter, PageRequest request, RequestContext ctx) {
        var limit = request.limit();
        var position = request.cursor() == null ? CompositeCursor.start(0) : CompositeCursor.decode(request.cursor());
        if (position.providerIndex() > providers.size()) {
            throw new BadRequestException("Invalid cursor '" + request.cursor() + "'");
        }
        var collected = new ArrayList<Submodel>();
        var index = position.providerIndex();
        var state = position;
        while (index < providers.size()) {
            if (limit != null && collected.size() >= limit) {
                return new Page<>(collected, Optional.of(state.encode()));
            }
            var remaining = limit == null ? null : limit - collected.size();
            var provider = providers.get(index);
            var providerRequest = new PageRequest(remaining, state.kind() == CompositeCursor.Kind.NATIVE
                    ? state.inner() : null);
            Page<Submodel> page;
            try {
                page = Objects.requireNonNull(provider.listSubmodels(filter, providerRequest, ctx),
                        "listSubmodels returned null");
            } catch (RuntimeException e) {
                if (errorPolicy == ListErrorPolicy.FAIL) {
                    throw e;
                }
                LOG.warn("Submodel provider {} failed while listing submodels; leaving it out (SKIP_AND_LOG)",
                        provider.getClass().getName(), e);
                index++;
                state = CompositeCursor.start(index);
                continue;
            }
            var items = page.items().stream().filter(Objects::nonNull).filter(sdkFilter(provider, filter)).toList();
            if (page.nextCursor().isPresent()) {
                if (remaining != null && page.items().size() > remaining) {
                    throw new IllegalStateException("Submodel provider " + provider.getClass().getName()
                            + " returned " + page.items().size() + " submodels and a cursor for limit " + remaining);
                }
                collected.addAll(items);
                return new Page<>(collected, Optional.of(
                        new CompositeCursor(index, CompositeCursor.Kind.NATIVE, page.nextCursor().get()).encode()));
            }
            if (state.kind() == CompositeCursor.Kind.NATIVE) {
                collected.addAll(items);
            } else {
                var after = state.kind() == CompositeCursor.Kind.SDK ? state.inner() : null;
                var sorted = items.stream().sorted(BY_ID)
                        .filter(s -> after == null || (s.getId() != null && s.getId().compareTo(after) > 0))
                        .toList();
                if (remaining != null && sorted.size() > remaining) {
                    var taken = sorted.subList(0, remaining);
                    collected.addAll(taken);
                    return new Page<>(collected, Optional.of(new CompositeCursor(index, CompositeCursor.Kind.SDK,
                            taken.getLast().getId()).encode()));
                }
                collected.addAll(sorted);
            }
            index++;
            state = CompositeCursor.start(index);
        }
        return new Page<>(collected, Optional.empty());
    }

    private static java.util.function.Predicate<Submodel> sdkFilter(SubmodelProvider provider, SubmodelFilter filter) {
        if (filter.isEmpty()) {
            return s -> true;
        }
        var supported = provider.supportedFilters();
        var semanticId = !supported.contains(FilterParameter.SEMANTIC_ID);
        var idShort = !supported.contains(FilterParameter.ID_SHORT);
        return s -> filter.matches(s, semanticId, idShort);
    }
}
