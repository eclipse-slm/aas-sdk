package org.eclipse.slm.aas.server.core.internal.handler;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.AasChangeEvent;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.error.ConflictException;
import org.eclipse.slm.aas.server.core.error.NotFoundException;
import org.eclipse.slm.aas.server.core.error.NotImplementedException;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.internal.json.AasServerJson;
import org.eclipse.slm.aas.server.core.internal.model.References;
import org.eclipse.slm.aas.server.core.internal.routing.Route;
import org.eclipse.slm.aas.server.core.internal.routing.ShellResolver;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.provider.PutResult;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.ThumbnailProvider;
import org.eclipse.slm.aas.server.core.provider.WritableShellProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.stream.Collectors;

/**
 * The writes of the AAS Repository and AAS Service full profiles: {@code POST /shells}; {@code PUT},
 * {@code DELETE /shells/{aasId}} and {@code PUT /aas}; {@code PUT …/asset-information}; {@code PUT},
 * {@code DELETE …/asset-information/thumbnail}; {@code POST …/submodel-refs}; {@code DELETE …/submodel-refs/{id}};
 * and {@code DELETE} of a submodel below a shell ({@code /shells/{aasId}/submodels/{smId}},
 * {@code /aas/submodels/{smId}}), which deletes the submodel and the shell's own reference to it.
 *
 * <p>The SDK writes only the references the shell provider stores itself: a reference contributed by a submodel
 * provider ({@code submodelIdsOf}) cannot be deleted through the shell (409), and is removed from the body of a
 * {@code PUT} of the shell unless the stored shell has it itself (clients typically send back the merged references
 * of a {@code GET}).
 *
 * <p>{@code DELETE} of a submodel below a shell is not atomic: the submodel is deleted first, then the shell's own
 * reference. If the second step fails, the submodel is gone but the reference stays (a dangling reference, which
 * the superpath then answers 404 for); the SDK logs a warning with both ids and answers with the failure.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class ShellWrites {

    private static final Logger LOG = LoggerFactory.getLogger(ShellWrites.class);

    private final AasEndpoint endpoint;
    private final ShellResolver resolver;
    private final ShellReads shellReads;
    private final SubmodelWrites submodelWrites;
    private final AasServerJson json = AasServerJson.shared();

    public ShellWrites(AasEndpoint endpoint, ShellResolver resolver, ShellReads shellReads,
                       SubmodelWrites submodelWrites) {
        this.endpoint = endpoint;
        this.resolver = resolver;
        this.shellReads = shellReads;
        this.submodelWrites = submodelWrites;
    }

    /** Serves the write and records its changes in {@code changes} once the providers succeeded. */
    public AasResponse write(Route route, String method, AasRequest request, RequestContext ctx, Changes changes) {
        return switch (route.kind()) {
            case SHELLS -> createShell(request, ctx, changes);
            case SHELL -> method.equals("PUT") ? putShell(route, request, ctx, changes)
                    : deleteShell(route, ctx, changes);
            case ASSET_INFORMATION -> putAssetInformation(route, request, ctx, changes);
            case THUMBNAIL -> method.equals("PUT") ? putThumbnail(route, request, ctx) : deleteThumbnail(route, ctx);
            case SUBMODEL_REFS -> addReference(route, request, ctx, changes);
            case SUBMODEL_REF -> deleteReference(route, ctx, changes);
            case SUBMODEL -> deleteSubmodel(route, ctx, changes);
            default -> throw new IllegalStateException("Not a shell write: " + route.describe(method));
        };
    }

    private AasResponse createShell(AasRequest request, RequestContext ctx, Changes changes) {
        var shell = RequestBodies.json(request, AssetAdministrationShell.class, "AssetAdministrationShell");
        var id = SubmodelWrites.requireId(shell.getId());
        var provider = resolver.providerFor(id).orElseThrow(() -> new BadRequestException(
                "No shell provider of this endpoint handles the id '" + id + "'"));
        var writable = writable(provider, id);
        requireStrictIdShort(shell);
        if (writable.getShell(id, ctx).isPresent()) {
            throw new ConflictException("Asset Administration Shell '" + id + "' already exists");
        }
        var created = writable.createShell(shell, ctx);
        changes.shell(AasChangeEvent.Type.SHELL_CREATED, id);
        return AasResponse.builder(201).header(AasResponse.CONTENT_TYPE, AasResponse.APPLICATION_JSON)
                .header("Location", endpoint.shellUrl(ctx, id))
                .body(json.write(created == null ? shell : created, AssetAdministrationShell.class)).build();
    }

    private AasResponse putShell(Route route, AasRequest request, RequestContext ctx, Changes changes) {
        var id = shellReads.shellId(route, ctx);
        var writable = writable(id);
        var shell = RequestBodies.json(request, AssetAdministrationShell.class, "AssetAdministrationShell");
        SubmodelWrites.requireSameId(id, shell.getId());
        requireStrictIdShort(shell);
        withoutContributedReferences(writable, id, shell, ctx);
        var result = writable.putShell(id, shell, ctx);
        changes.shell(result == PutResult.CREATED ? AasChangeEvent.Type.SHELL_CREATED
                : AasChangeEvent.Type.SHELL_UPDATED, id);
        // 201 only for /shells/{aasId} from V3.1. PUT /aas is 204 only: the AAS Service SSP-001 YAMLs, which are
        // authoritative for status codes, list 204 only (the V3.1/V3.2 Entire-API-Collection lists 201 and 204)
        if (result == PutResult.CREATED && route.scope() != Route.Scope.AAS
                && endpoint.apiVersion().isAtLeast(ApiVersion.V3_1)) {
            return AasResponse.builder(201).header(AasResponse.CONTENT_TYPE, AasResponse.APPLICATION_JSON)
                    .header("Location", Locations.requestUrl(ctx, request.rawPath()))
                    .body(json.write(shell, AssetAdministrationShell.class)).build();
        }
        return AasResponse.builder(204).build();
    }

    /**
     * Removes from the body the references to submodels that a submodel provider contributes and that the stored
     * shell does not have itself, as {@link WritableShellProvider} promises.
     */
    private void withoutContributedReferences(WritableShellProvider writable, String id,
                                              AssetAdministrationShell shell, RequestContext ctx) {
        if (shell.getSubmodels() == null || shell.getSubmodels().isEmpty()) {
            return;
        }
        var contributed = shellReads.contributedSubmodelIds(id, ctx);
        if (contributed.isEmpty()) {
            return;
        }
        var own = new HashSet<String>();
        writable.getShell(id, ctx).map(AssetAdministrationShell::getSubmodels).ifPresent(references ->
                references.forEach(r -> References.submodelIdOf(r).ifPresent(own::add)));
        shell.setSubmodels(shell.getSubmodels().stream().filter(r -> References.submodelIdOf(r)
                .map(submodelId -> own.contains(submodelId) || !contributed.contains(submodelId))
                .orElse(true)).collect(Collectors.toCollection(ArrayList::new)));
    }

    private AasResponse deleteShell(Route route, RequestContext ctx, Changes changes) {
        var id = route.shellId();
        if (!writable(id).deleteShell(id, ctx)) {
            throw ShellReads.shellNotFound(id);
        }
        changes.shell(AasChangeEvent.Type.SHELL_DELETED, id);
        return AasResponse.builder(204).build();
    }

    private AasResponse putAssetInformation(Route route, AasRequest request, RequestContext ctx, Changes changes) {
        var id = shellReads.shellId(route, ctx);
        var writable = writable(id);
        shellReads.shell(id, ctx);
        var assetInformation = RequestBodies.json(request, AssetInformation.class, "AssetInformation");
        writable.putAssetInformation(id, assetInformation, ctx);
        changes.shell(AasChangeEvent.Type.SHELL_UPDATED, id);
        return AasResponse.builder(204).build();
    }

    private AasResponse putThumbnail(Route route, AasRequest request, RequestContext ctx) {
        var id = shellReads.shellId(route, ctx);
        var thumbnails = thumbnails(id);
        shellReads.shell(id, ctx);
        thumbnails.putThumbnail(id, RequestBodies.file(request), ctx);
        return AasResponse.builder(204).build();
    }

    private AasResponse deleteThumbnail(Route route, RequestContext ctx) {
        var id = shellReads.shellId(route, ctx);
        var thumbnails = thumbnails(id);
        shellReads.shell(id, ctx);
        if (!thumbnails.deleteThumbnail(id, ctx)) {
            throw new NotFoundException("Asset Administration Shell '" + id + "' has no thumbnail");
        }
        return AttachmentResponses.deleted();
    }

    private AasResponse addReference(Route route, AasRequest request, RequestContext ctx, Changes changes) {
        var id = shellReads.shellId(route, ctx);
        var writable = writable(id);
        var shell = shellReads.shell(id, ctx);
        var reference = RequestBodies.json(request, Reference.class, "Reference");
        var submodelId = References.submodelIdOf(reference).orElseThrow(() -> new BadRequestException(
                "The reference must be a ModelReference whose first key is a Submodel"));
        if (shellReads.references(shell, ctx).stream()
                .anyMatch(r -> References.submodelIdOf(r).filter(submodelId::equals).isPresent())) {
            throw new ConflictException("Asset Administration Shell '" + id + "' already references submodel '"
                    + submodelId + "'");
        }
        writable.addSubmodelReference(id, reference, ctx);
        changes.reference(AasChangeEvent.Type.SUBMODEL_REFERENCE_ADDED, id, submodelId);
        var location = route.scope() == Route.Scope.AAS ? endpoint.aasServiceSubmodelUrl(ctx, submodelId)
                : endpoint.superpathSubmodelUrl(ctx, id, submodelId);
        return AasResponse.builder(201).header(AasResponse.CONTENT_TYPE, AasResponse.APPLICATION_JSON)
                .header("Location", location).body(json.write(reference, Reference.class)).build();
    }

    private AasResponse deleteReference(Route route, RequestContext ctx, Changes changes) {
        var id = shellReads.shellId(route, ctx);
        var writable = writable(id);
        var shell = shellReads.shell(id, ctx);
        var submodelId = route.submodelId();
        if (!writable.deleteSubmodelReference(id, submodelId, ctx)) {
            throw notOwnReference(shell, submodelId, ctx);
        }
        changes.reference(AasChangeEvent.Type.SUBMODEL_REFERENCE_REMOVED, id, submodelId);
        return AasResponse.builder(204).build();
    }

    /**
     * {@code DELETE /shells/{aasId}/submodels/{smId}} and {@code /aas/submodels/{smId}}: the shell must reference the
     * submodel (404); its own reference is removed after the submodel is deleted, so both providers must be
     * writable (501). A reference contributed by a submodel provider disappears with the submodel. Not atomic: if
     * removing the reference fails after the submodel was deleted, a warning is logged and the failure answered.
     */
    private AasResponse deleteSubmodel(Route route, RequestContext ctx, Changes changes) {
        shellReads.requireReference(route, ctx);
        var id = shellReads.shellId(route, ctx);
        var submodelId = route.submodelId();
        var shell = shellReads.shell(id, ctx);
        var ownReference = shell.getSubmodels() != null && shell.getSubmodels().stream()
                .anyMatch(r -> References.submodelIdOf(r).filter(submodelId::equals).isPresent());
        var shellProvider = ownReference ? writable(id) : null;
        var submodelProvider = submodelWrites.writable(submodelId);
        if (!submodelProvider.deleteSubmodel(submodelId, ctx)) {
            throw SubmodelWrites.submodelNotFound(submodelId);
        }
        if (shellProvider != null) {
            try {
                shellProvider.deleteSubmodelReference(id, submodelId, ctx);
            } catch (RuntimeException e) {
                LOG.warn("Submodel '{}' was deleted, but the reference of Asset Administration Shell '{}' to it could"
                        + " not be removed and now dangles", submodelId, id, e);
                throw e;
            }
        }
        changes.belowShell(id);
        changes.submodel(AasChangeEvent.Type.SUBMODEL_DELETED, submodelId);
        if (shellProvider != null) {
            changes.reference(AasChangeEvent.Type.SUBMODEL_REFERENCE_REMOVED, id, submodelId);
        }
        return AasResponse.builder(204).build();
    }

    private RuntimeException notOwnReference(AssetAdministrationShell shell, String submodelId, RequestContext ctx) {
        if (shellReads.references(shell, ctx).stream()
                .anyMatch(r -> References.submodelIdOf(r).filter(submodelId::equals).isPresent())) {
            return new ConflictException("The reference of Asset Administration Shell '" + shell.getId()
                    + "' to submodel '" + submodelId + "' comes from a submodel provider and cannot be deleted"
                    + " through the shell");
        }
        return new NotFoundException("Asset Administration Shell '" + shell.getId()
                + "' does not reference submodel '" + submodelId + "'");
    }

    private WritableShellProvider writable(String shellId) {
        var provider = resolver.providerFor(shellId).orElseThrow(() -> ShellReads.shellNotFound(shellId));
        return writable(provider, shellId);
    }

    private static WritableShellProvider writable(Object provider, String shellId) {
        if (!(provider instanceof WritableShellProvider writable)) {
            throw new NotImplementedException("Asset Administration Shell '" + shellId + "' is read-only: its"
                    + " provider does not implement WritableShellProvider");
        }
        return writable;
    }

    private ThumbnailProvider thumbnails(String shellId) {
        var provider = resolver.providerFor(shellId).orElseThrow(() -> ShellReads.shellNotFound(shellId));
        if (!(provider instanceof ThumbnailProvider thumbnails)) {
            throw new NotImplementedException("The provider of Asset Administration Shell '" + shellId
                    + "' does not implement ThumbnailProvider");
        }
        return thumbnails;
    }

    private static void requireStrictIdShort(AssetAdministrationShell shell) {
        if (shell.getIdShort() != null && !IdShortPath.isStrictIdShort(shell.getIdShort())) {
            throw new BadRequestException("Invalid idShort '" + shell.getIdShort()
                    + "': expected [A-Za-z][A-Za-z0-9_-]*");
        }
    }
}
