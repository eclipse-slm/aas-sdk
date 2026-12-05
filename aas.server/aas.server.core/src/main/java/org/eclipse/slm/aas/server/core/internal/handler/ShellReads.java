package org.eclipse.slm.aas.server.core.internal.handler;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.error.NotFoundException;
import org.eclipse.slm.aas.server.core.error.NotImplementedException;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.internal.json.AasServerJson;
import org.eclipse.slm.aas.server.core.internal.model.References;
import org.eclipse.slm.aas.server.core.internal.routing.ModifierRules;
import org.eclipse.slm.aas.server.core.internal.routing.OffsetCursor;
import org.eclipse.slm.aas.server.core.internal.routing.Representation;
import org.eclipse.slm.aas.server.core.internal.routing.Route;
import org.eclipse.slm.aas.server.core.internal.routing.RouteKind;
import org.eclipse.slm.aas.server.core.internal.routing.ShellLister;
import org.eclipse.slm.aas.server.core.internal.routing.ShellResolver;
import org.eclipse.slm.aas.server.core.internal.routing.SubmodelReferences;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.ShellProvider;
import org.eclipse.slm.aas.server.core.provider.ThumbnailProvider;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The GETs of the AAS Repository and AAS Service read profiles on shells: {@code /shells} (and {@code $reference}),
 * {@code /shells/{aasId}} or {@code /aas} (and {@code $reference}), {@code asset-information}, its {@code thumbnail}
 * and {@code submodel-refs}; and the check that guards the superpaths {@code /shells/{aasId}/submodels/{smId}/…} and
 * {@code /aas/submodels/{smId}/…}.
 *
 * <p>Every shell the server writes carries the merged submodel references ({@link SubmodelReferences}), in lists too.
 * The shell id of {@code /aas} comes from {@link AasEndpoint#aasServiceShellId(RequestContext)}.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class ShellReads {

    private final AasEndpoint endpoint;
    private final ShellResolver resolver;
    private final ShellLister lister;
    private final SubmodelReferences references;
    private final AasServerJson json = AasServerJson.shared();

    public ShellReads(AasEndpoint endpoint, ShellResolver resolver, ShellLister lister, SubmodelReferences references) {
        this.endpoint = endpoint;
        this.resolver = resolver;
        this.lister = lister;
        this.references = references;
    }

    public AasResponse read(Route route, Map<String, List<String>> query, RequestContext ctx) {
        ModifierRules.parse(route, query, "GET");
        if (route.kind() == RouteKind.SHELLS) {
            QueryFilters.rejectChangeTracking(endpoint.apiVersion(), query);
            return shells(route.representation(), query, ctx);
        }
        var shellId = shellId(route, ctx);
        var shell = resolver.shell(shellId, ctx).orElseThrow(() -> shellNotFound(shellId));
        return switch (route.kind()) {
            case SHELL -> route.representation() == Representation.REFERENCE
                    ? AasResponse.json(200, json.write(References.ofShell(shell.getId()), Reference.class))
                    : AasResponse.json(200, json.write(view(shell, ctx), AssetAdministrationShell.class));
            case ASSET_INFORMATION -> AasResponse.json(200, json.write(assetInformation(shell), AssetInformation.class));
            case THUMBNAIL -> thumbnail(shell, ctx);
            case SUBMODEL_REFS -> submodelReferences(shell, query, ctx);
            default -> throw new IllegalStateException("Not a shell read route: " + route);
        };
    }

    /**
     * For a superpath route ({@code /shells/{aasId}/submodels/{smId}/…} or {@code /aas/submodels/{smId}/…}): 404
     * unless the shell exists and references the submodel, itself or through a submodel provider.
     */
    public void requireReference(Route route, RequestContext ctx) {
        var shellId = shellId(route, ctx);
        var shell = resolver.shell(shellId, ctx).orElseThrow(() -> shellNotFound(shellId));
        if (!references.contains(shell, route.submodelId(), ctx)) {
            throw new NotFoundException("Submodel '" + route.submodelId()
                    + "' is not referenced by Asset Administration Shell '" + shellId + "'");
        }
    }

    /**
     * A copy of the shell with the merged submodel references, for a single-resource read: a failing submodel
     * provider fails the call, whatever the list error policy.
     */
    public AssetAdministrationShell view(AssetAdministrationShell shell, RequestContext ctx) {
        var copy = json.copy(shell, AssetAdministrationShell.class);
        copy.setSubmodels(references.of(shell, ctx));
        return copy;
    }

    /** Like {@link #view}, for an item of a list: a failing submodel provider is handled by the list error policy. */
    public AssetAdministrationShell listedView(AssetAdministrationShell shell, RequestContext ctx) {
        var copy = json.copy(shell, AssetAdministrationShell.class);
        copy.setSubmodels(references.ofListed(shell, ctx));
        return copy;
    }

    /** The shell, or 404; for {@code /serialization}. */
    public AssetAdministrationShell shell(String shellId, RequestContext ctx) {
        return resolver.shell(shellId, ctx).orElseThrow(() -> shellNotFound(shellId));
    }

    /** The shell id of a shell route: the path's, or for {@code /aas/…} the configured one (404 if none). */
    public String shellId(Route route, RequestContext ctx) {
        if (route.scope() == Route.Scope.AAS) {
            return endpoint.aasServiceShellId(ctx).orElseThrow(() ->
                    new NotFoundException("This endpoint serves no Asset Administration Shell for this request"));
        }
        return route.shellId();
    }

    private AasResponse shells(Representation representation, Map<String, List<String>> query, RequestContext ctx) {
        var page = lister.list(QueryFilters.shellFilter(query), SubmodelReads.pageRequest(query), ctx);
        byte[] body = representation == Representation.REFERENCE
                ? json.writePage(page.items().stream().map(s -> References.ofShell(s.getId())).toList(),
                        page.nextCursor(), Reference.class)
                : json.writePage(page.items().stream().map(s -> listedView(s, ctx)).toList(), page.nextCursor(),
                        AssetAdministrationShell.class);
        return AasResponse.json(200, body);
    }

    private static AssetInformation assetInformation(AssetAdministrationShell shell) {
        if (shell.getAssetInformation() == null) {
            throw new NotFoundException("Asset Administration Shell '" + shell.getId() + "' has no asset information");
        }
        return shell.getAssetInformation();
    }

    /**
     * {@code GET …/asset-information/thumbnail}: the content from the {@link ThumbnailProvider} of the shell (404 if
     * it has none). Without the capability 404 if the shell has no default thumbnail, otherwise 501: its
     * {@code path} may point anywhere.
     */
    private AasResponse thumbnail(AssetAdministrationShell shell, RequestContext ctx) {
        var info = shell.getAssetInformation();
        var path = info == null || info.getDefaultThumbnail() == null ? null : info.getDefaultThumbnail().getPath();
        if (resolver.providerFor(shell.getId()).orElse(null) instanceof ThumbnailProvider thumbnails) {
            var thumbnail = thumbnails.getThumbnail(shell.getId(), ctx).orElseThrow(() -> noThumbnail(shell));
            var fallback = path == null || path.isBlank() ? "thumbnail" : path.substring(path.lastIndexOf('/') + 1);
            return AttachmentResponses.of(thumbnail, fallback);
        }
        if (path == null) {
            throw noThumbnail(shell);
        }
        throw new NotImplementedException("The provider of Asset Administration Shell '" + shell.getId()
                + "' does not implement ThumbnailProvider: its thumbnail is not served");
    }

    private static NotFoundException noThumbnail(AssetAdministrationShell shell) {
        return new NotFoundException("Asset Administration Shell '" + shell.getId() + "' has no thumbnail");
    }

    /** The merged references, paged in their order with an offset cursor ({@link OffsetCursor#encodeReferences}). */
    private AasResponse submodelReferences(AssetAdministrationShell shell, Map<String, List<String>> query,
                                           RequestContext ctx) {
        var all = references.of(shell, ctx);
        var request = SubmodelReads.pageRequest(query);
        var start = request.cursor() == null ? 0 : OffsetCursor.decodeReferences(request.cursor());
        if (start > all.size()) {
            throw new BadRequestException("Invalid cursor '" + request.cursor() + "'");
        }
        var end = request.limit() == null ? all.size() : (int) Math.min(all.size(), (long) start + request.limit());
        Optional<String> next = end < all.size() ? Optional.of(OffsetCursor.encodeReferences(end)) : Optional.empty();
        return AasResponse.json(200, json.writePage(all.subList(start, end), next, Reference.class));
    }

    /** The provider of a shell id, if any handles it. */
    public Optional<ShellProvider> providerFor(String shellId) {
        return resolver.providerFor(shellId);
    }

    /** The merged submodel references of the shell (see {@link SubmodelReferences#of}). */
    public List<Reference> references(AssetAdministrationShell shell, RequestContext ctx) {
        return references.of(shell, ctx);
    }

    /** The submodel ids that submodel providers contribute to the shell (see {@link SubmodelReferences#contributedIds}). */
    public java.util.Set<String> contributedSubmodelIds(String shellId, RequestContext ctx) {
        return references.contributedIds(shellId, ctx);
    }

    static NotFoundException shellNotFound(String id) {
        return new NotFoundException("Asset Administration Shell '" + id + "' not found");
    }
}
