package org.eclipse.slm.aas.server.core.internal.routing;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.server.core.endpoint.ListErrorPolicy;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.provider.FilterParameter;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.ShellFilter;
import org.eclipse.slm.aas.server.core.provider.ShellProvider;

import java.util.List;
import java.util.function.Predicate;

/**
 * Builds one page of {@code GET /shells} from all shell providers, see {@link MergedLister}. Filters a provider does
 * not declare in {@link ShellProvider#supportedFilters()} are applied here.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class ShellLister {

    private final MergedLister<ShellProvider, AssetAdministrationShell> lister;

    public ShellLister(List<ShellProvider> providers, ListErrorPolicy errorPolicy) {
        this.lister = new MergedLister<>(CompositeCursor.SHELLS, "shell", providers,
                errorPolicy, AssetAdministrationShell::getId, AssetAdministrationShell::getIdShort);
    }

    /**
     * @throws BadRequestException if the cursor is invalid or does not belong to this list of providers, or a
     *                             provider rejects its inner cursor
     */
    public Page<AssetAdministrationShell> list(ShellFilter filter, PageRequest request, RequestContext ctx) {
        return lister.list(request, (provider, page) -> provider.listShells(filter, page, ctx),
                provider -> sdkFilter(provider, filter));
    }

    private static Predicate<AssetAdministrationShell> sdkFilter(ShellProvider provider, ShellFilter filter) {
        if (filter.isEmpty()) {
            return s -> true;
        }
        var supported = provider.supportedFilters();
        var remaining = filter.withAssetIds(supported.contains(FilterParameter.ASSET_IDS) ? List.of() : filter.assetIds())
                .withIdShort(supported.contains(FilterParameter.ID_SHORT) ? null : filter.idShort());
        return remaining::matches;
    }
}
