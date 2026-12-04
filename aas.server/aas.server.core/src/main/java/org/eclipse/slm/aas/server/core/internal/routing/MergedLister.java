package org.eclipse.slm.aas.server.core.internal.routing;

import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.server.core.endpoint.ListErrorPolicy;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Builds one page of a merged list ({@code GET /shells}, {@code /submodels} or {@code /concept-descriptions}) from all
 * providers of one kind, in registration order, with an opaque {@link CompositeCursor}.
 *
 * <ul>
 *   <li>A provider that returns a cursor pages natively: its page is taken as is (filtered, never sliced) and its
 *   cursor is passed back to it for the next page. It must not return more than the requested limit.</li>
 *   <li>A provider that returns no cursor is complete: its items are sorted by id and the SDK pages them, the
 *   cursor remembering the last id. On the next request the provider is asked again and the SDK continues after
 *   that id.</li>
 *   <li>A page may end at a provider boundary and be shorter than the limit; a full page whose last provider is
 *   exhausted still carries a cursor to the next provider (which may lead to an empty last page).</li>
 *   <li>Items without id are left out (with a warning): they cannot be addressed and would break the id order.</li>
 *   <li>Every cursor carries the fingerprint of its provider, see {@link CompositeCursor}; a cursor that does not
 *   fit the provider list, or that a provider rejects (a {@code BadRequestException} or an
 *   {@code IllegalArgumentException} while parsing its inner cursor), is a 400, also under
 *   {@link ListErrorPolicy#SKIP_AND_LOG}.</li>
 *   <li>Filters a provider does not apply itself are applied here (the {@code sdkFilter} of {@link #list}).</li>
 *   <li>A failing provider fails the list ({@link ListErrorPolicy#FAIL}) or is left out with a warning
 *   ({@link ListErrorPolicy#SKIP_AND_LOG}).</li>
 * </ul>
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 *
 * @param <P> the provider type
 * @param <T> the item type
 */
public final class MergedLister<P, T> {

    private static final Logger LOG = LoggerFactory.getLogger(MergedLister.class);

    /** Asks one provider for one page. */
    @FunctionalInterface
    public interface Source<P, T> {
        Page<T> list(P provider, PageRequest request);
    }

    private final String list;
    private final String kind;
    private final List<P> providers;
    private final ListErrorPolicy errorPolicy;
    private final Function<T, String> idOf;
    private final Function<T, String> idShortOf;

    /**
     * @param list        the {@link CompositeCursor} list marker, e.g. {@link CompositeCursor#SUBMODELS}
     * @param kind        the item kind for messages, e.g. {@code "submodel"}
     * @param providers   the providers in registration order
     * @param errorPolicy what a failing provider does to the list
     * @param idOf        the id of an item ({@code null} if it has none)
     * @param idShortOf   the idShort of an item, for the warning about items without id
     */
    public MergedLister(String list, String kind, List<P> providers, ListErrorPolicy errorPolicy, Function<T, String> idOf,
                        Function<T, String> idShortOf) {
        this.list = Objects.requireNonNull(list, "list");
        this.kind = Objects.requireNonNull(kind, "kind");
        this.providers = List.copyOf(providers);
        this.errorPolicy = Objects.requireNonNull(errorPolicy, "errorPolicy");
        this.idOf = Objects.requireNonNull(idOf, "idOf");
        this.idShortOf = Objects.requireNonNull(idShortOf, "idShortOf");
    }

    /**
     * @param request   {@code limit} ({@code null}: everything) and the composite cursor of a previous page
     * @param source    asks a provider for a page (the request carries the provider's native cursor, if any)
     * @param sdkFilter the filter the SDK applies to a provider's items (the filters the provider does not apply)
     * @throws BadRequestException if the cursor is invalid or does not belong to this list of providers, or a
     *                             provider rejects its inner cursor
     */
    public Page<T> list(PageRequest request, Source<P, T> source, Function<P, Predicate<T>> sdkFilter) {
        var limit = request.limit();
        var position = request.cursor() == null ? start(0) : checked(CompositeCursor.decode(request.cursor()),
                request.cursor());
        var collected = new ArrayList<T>();
        var index = position.providerIndex();
        var state = position;
        var byId = Comparator.comparing(idOf);
        while (index < providers.size()) {
            if (limit != null && collected.size() >= limit) {
                return new Page<>(collected, Optional.of(state.encode()));
            }
            var remaining = limit == null ? null : limit - collected.size();
            var provider = providers.get(index);
            var nativeCursor = state.kind() == CompositeCursor.Kind.NATIVE ? state.inner() : null;
            var providerRequest = new PageRequest(remaining, nativeCursor);
            Page<T> page;
            try {
                page = Objects.requireNonNull(source.list(provider, providerRequest), "the provider returned null");
            } catch (RuntimeException e) {
                if (nativeCursor != null && e instanceof BadRequestException) {
                    throw e;
                }
                if (nativeCursor != null && e instanceof IllegalArgumentException) {
                    throw new BadRequestException("Invalid cursor '" + request.cursor() + "'", e);
                }
                if (errorPolicy == ListErrorPolicy.FAIL) {
                    throw e;
                }
                LOG.warn("{} provider {} failed while listing; leaving it out (SKIP_AND_LOG)", capitalized(),
                        provider.getClass().getName(), e);
                index++;
                state = start(index);
                continue;
            }
            var filter = sdkFilter.apply(provider);
            var items = page.items().stream().filter(item -> hasId(item, provider)).filter(filter).toList();
            if (page.nextCursor().isPresent()) {
                if (remaining != null && page.items().size() > remaining) {
                    throw new IllegalStateException(capitalized() + " provider " + provider.getClass().getName()
                            + " returned " + page.items().size() + " items and a cursor for limit " + remaining);
                }
                collected.addAll(items);
                return new Page<>(collected, Optional.of(new CompositeCursor(list, index,
                        CompositeCursor.fingerprint(provider), CompositeCursor.Kind.NATIVE, page.nextCursor().get())
                        .encode()));
            }
            if (state.kind() == CompositeCursor.Kind.NATIVE) {
                collected.addAll(items);
            } else {
                var after = state.kind() == CompositeCursor.Kind.SDK ? state.inner() : null;
                var sorted = items.stream().sorted(byId)
                        .filter(item -> after == null || idOf.apply(item).compareTo(after) > 0)
                        .toList();
                if (remaining != null && sorted.size() > remaining) {
                    var taken = sorted.subList(0, remaining);
                    collected.addAll(taken);
                    return new Page<>(collected, Optional.of(new CompositeCursor(list, index,
                            CompositeCursor.fingerprint(provider), CompositeCursor.Kind.SDK,
                            idOf.apply(taken.getLast())).encode()));
                }
                collected.addAll(sorted);
            }
            index++;
            state = start(index);
        }
        return new Page<>(collected, Optional.empty());
    }

    /** The start of provider {@code index}, or of the end behind the last provider. */
    private CompositeCursor start(int index) {
        return CompositeCursor.start(list, index, index < providers.size() ? CompositeCursor.fingerprint(providers.get(index))
                : CompositeCursor.END_FINGERPRINT);
    }

    private CompositeCursor checked(CompositeCursor cursor, String raw) {
        var expected = start(cursor.providerIndex() > providers.size() ? providers.size() : cursor.providerIndex())
                .fingerprint();
        if (cursor.providerIndex() > providers.size() || !cursor.list().equals(list) || !cursor.fingerprint().equals(expected)
                || (cursor.providerIndex() == providers.size() && cursor.kind() != CompositeCursor.Kind.START)) {
            throw new BadRequestException("Invalid cursor '" + raw + "'");
        }
        return cursor;
    }

    private boolean hasId(T item, P provider) {
        if (item == null) {
            return false;
        }
        if (idOf.apply(item) == null) {
            LOG.warn("{} provider {} returned a {} without id (idShort '{}'); leaving it out", capitalized(),
                    provider.getClass().getName(), kind, idShortOf.apply(item));
            return false;
        }
        return true;
    }

    private String capitalized() {
        return Character.toUpperCase(kind.charAt(0)) + kind.substring(1);
    }
}
