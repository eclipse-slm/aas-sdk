package org.eclipse.slm.aas.server.core.internal.handler;

import org.eclipse.digitaltwin.aas4j.v3.model.Capability;
import org.eclipse.digitaltwin.aas4j.v3.model.Operation;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementList;
import org.eclipse.slm.aas.core.valueonly.ValueOnlyMapper;
import org.eclipse.slm.aas.core.valueonly.ValueOnlyMappingException;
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
import org.eclipse.slm.aas.server.core.internal.model.IdShortRules;
import org.eclipse.slm.aas.server.core.internal.model.Patches;
import org.eclipse.slm.aas.server.core.internal.model.SubmodelEdits;
import org.eclipse.slm.aas.server.core.internal.routing.Route;
import org.eclipse.slm.aas.server.core.internal.routing.RouteKind;
import org.eclipse.slm.aas.server.core.internal.routing.SubmodelResolver;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.provider.PutResult;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.WritableSubmodelProvider;

/**
 * The writes of the Submodel Repository and Submodel Service full profiles, through {@link WritableSubmodelProvider}:
 * {@code POST /submodels}; {@code PUT}, {@code PATCH} (also {@code $metadata}, {@code $value}) and {@code DELETE} of
 * submodels and elements; {@code POST} of elements. The same requests below the superpaths arrive here after the
 * superpath check.
 *
 * <p>Order of checks: the idShort path of the request follows the strict rule (400); a provider handles the
 * submodel id (404, or 400 for {@code POST /submodels}); it is writable (501); the body is readable (400); ids and
 * idShorts of path and body agree (400); the new id or idShort is free (409); the parent exists (404).
 *
 * <p>Answers: {@code POST} 201 with {@code Location} and the created resource; {@code PUT} 204, or 201 with
 * {@code Location} and the body if the provider created the resource and the YAML of the version defines 201 for
 * the path (see {@link #createdAllowed}); {@code PATCH} and {@code DELETE} 204.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class SubmodelWrites {

    private final AasEndpoint endpoint;
    private final SubmodelResolver resolver;
    private final ValueOnlyMapper valueOnly;
    private final AasServerJson json = AasServerJson.shared();

    public SubmodelWrites(AasEndpoint endpoint, SubmodelResolver resolver) {
        this.endpoint = endpoint;
        this.resolver = resolver;
        this.valueOnly = ValueOnlyMapper.forVersion(endpoint.apiVersion());
    }

    /**
     * Serves the write and records the changes of submodels (not of elements) in {@code changes} once the provider
     * succeeded.
     */
    public AasResponse write(Route route, String method, AasRequest request, RequestContext ctx, Changes changes) {
        return switch (route.kind()) {
            case SUBMODELS -> createSubmodel(request, ctx, changes);
            case SUBMODEL -> switch (method) {
                case "PUT" -> putSubmodel(route, request, ctx, changes);
                case "PATCH" -> patchSubmodel(route, request, ctx, changes);
                case "DELETE" -> deleteSubmodel(route, ctx, changes);
                default -> throw unexpected(route, method);
            };
            case ELEMENTS -> createElement(route, null, request, ctx);
            case ELEMENT -> {
                var path = IdShortRules.strictPath(route.idShortPath());
                yield switch (method) {
                    case "POST" -> createElement(route, path, request, ctx);
                    case "PUT" -> putElement(route, path, request, ctx);
                    case "PATCH" -> patchElement(route, path, request, ctx);
                    case "DELETE" -> deleteElement(route, path, ctx);
                    default -> throw unexpected(route, method);
                };
            }
            default -> throw unexpected(route, method);
        };
    }

    /**
     * The writable provider of a submodel id: 404 if no provider handles it, 501 if its provider cannot write.
     */
    public WritableSubmodelProvider writable(String submodelId) {
        var provider = resolver.providerFor(submodelId).orElseThrow(() -> submodelNotFound(submodelId));
        if (!(provider instanceof WritableSubmodelProvider writable)) {
            throw new NotImplementedException("Submodel '" + submodelId + "' is read-only: its provider does not"
                    + " implement WritableSubmodelProvider");
        }
        return writable;
    }

    private AasResponse createSubmodel(AasRequest request, RequestContext ctx, Changes changes) {
        var submodel = RequestBodies.json(request, Submodel.class, "Submodel");
        var id = requireId(submodel.getId());
        var provider = resolver.providerFor(id).orElseThrow(() -> new BadRequestException(
                "No submodel provider of this endpoint handles the id '" + id + "'"));
        if (!(provider instanceof WritableSubmodelProvider writable)) {
            throw new NotImplementedException("Submodels with the id '" + id + "' are read-only: their provider"
                    + " does not implement WritableSubmodelProvider");
        }
        IdShortRules.requireStrict(submodel);
        if (writable.getSubmodel(id, ctx).isPresent()) {
            throw new ConflictException("Submodel '" + id + "' already exists");
        }
        var created = writable.createSubmodel(submodel, ctx);
        changes.submodel(AasChangeEvent.Type.SUBMODEL_CREATED, id);
        return AasResponse.builder(201).header(AasResponse.CONTENT_TYPE, AasResponse.APPLICATION_JSON)
                .header("Location", endpoint.submodelUrl(ctx, id))
                .body(json.write(created == null ? submodel : created, Submodel.class)).build();
    }

    private AasResponse putSubmodel(Route route, AasRequest request, RequestContext ctx, Changes changes) {
        var id = route.submodelId();
        var provider = writable(id);
        var submodel = RequestBodies.json(request, Submodel.class, "Submodel");
        requireSameId(id, submodel.getId());
        IdShortRules.requireStrict(submodel);
        var result = provider.putSubmodel(id, submodel, ctx);
        changes.submodel(result == PutResult.CREATED ? AasChangeEvent.Type.SUBMODEL_CREATED
                : AasChangeEvent.Type.SUBMODEL_UPDATED, id);
        return put(route, result, json.write(submodel, Submodel.class), request, ctx);
    }

    private AasResponse patchSubmodel(Route route, AasRequest request, RequestContext ctx, Changes changes) {
        var id = route.submodelId();
        var provider = writable(id);
        var current = provider.getSubmodel(id, ctx).orElseThrow(() -> submodelNotFound(id));
        Submodel patched = switch (route.representation()) {
            case NORMAL -> {
                var patch = RequestBodies.jsonPatch(request, Submodel.class, "Submodel");
                // a different id is 400, and so is "id": null, which the merge would apply as removing the id
                // (like "idShort": null of an element); an absent id keeps the current one
                var idNode = patch.tree().get("id");
                if (idNode != null && idNode.isNull()) {
                    throw new BadRequestException("The id of a submodel cannot be removed (\"id\": null)");
                }
                if (patch.value().getId() != null) {
                    requireSameId(id, patch.value().getId());
                }
                var merged = Patches.merge(current, patch.tree());
                requireSameId(id, merged.getId());
                yield merged;
            }
            case METADATA -> {
                var metadata = RequestBodies.json(request, Submodel.class, "Submodel metadata");
                if (metadata.getId() != null) {
                    requireSameId(id, metadata.getId());
                }
                var result = Patches.withMetadata(current, metadata);
                result.setId(id);
                yield result;
            }
            case VALUE -> {
                var values = RequestBodies.valueOnly(request);
                try {
                    yield valueOnly.applyValues(current, values);
                } catch (ValueOnlyMappingException e) {
                    throw new BadRequestException("The ValueOnly body does not fit submodel '" + id + "': "
                            + e.getMessage(), e);
                }
            }
            default -> throw unexpected(route, "PATCH");
        };
        IdShortRules.requireStrict(patched);
        provider.putSubmodel(id, patched, ctx);
        changes.submodel(AasChangeEvent.Type.SUBMODEL_UPDATED, id);
        return AasResponse.builder(204).build();
    }

    private AasResponse deleteSubmodel(Route route, RequestContext ctx, Changes changes) {
        var id = route.submodelId();
        if (!writable(id).deleteSubmodel(id, ctx)) {
            throw submodelNotFound(id);
        }
        changes.submodel(AasChangeEvent.Type.SUBMODEL_DELETED, id);
        return AasResponse.builder(204).build();
    }

    private AasResponse createElement(Route route, IdShortPath parent, AasRequest request, RequestContext ctx) {
        var id = route.submodelId();
        var provider = writable(id);
        var element = RequestBodies.json(request, SubmodelElement.class, "SubmodelElement");
        var submodel = provider.getSubmodel(id, ctx).orElseThrow(() -> submodelNotFound(id));
        var listItem = parent != null && parent.find(submodel).orElse(null) instanceof SubmodelElementList;
        IdShortRules.requireStrict(element, listItem);
        // a dry run on the current submodel: 404 for a missing parent, 409 for a taken idShort, 400 for a parent
        // that cannot contain elements, whatever the provider's own implementation checks
        SubmodelEdits.insert(submodel, parent, element);
        var path = provider.createSubmodelElement(id, parent, element, ctx);
        return AasResponse.builder(201).header(AasResponse.CONTENT_TYPE, AasResponse.APPLICATION_JSON)
                .header("Location", Locations.elementUrl(ctx, request.rawPath(), parent != null, path))
                .body(json.write(element, SubmodelElement.class)).build();
    }

    private AasResponse putElement(Route route, IdShortPath path, AasRequest request, RequestContext ctx) {
        var id = route.submodelId();
        var provider = writable(id);
        var element = RequestBodies.json(request, SubmodelElement.class, "SubmodelElement");
        var listItem = path.segments().getLast() instanceof IdShortPath.Index;
        if (!listItem) {
            requireSameIdShort(path, element.getIdShort());
        }
        IdShortRules.requireStrict(element, listItem);
        requireParent(id, path, ctx);
        return put(route, provider.putSubmodelElement(id, path, element, ctx),
                json.write(element, SubmodelElement.class), request, ctx);
    }

    private AasResponse patchElement(Route route, IdShortPath path, AasRequest request, RequestContext ctx) {
        var id = route.submodelId();
        var provider = writable(id);
        var current = provider.getSubmodelElement(id, path, ctx).orElseThrow(() -> elementNotFound(id, path));
        var listItem = path.segments().getLast() instanceof IdShortPath.Index;
        SubmodelElement patched = switch (route.representation()) {
            case NORMAL -> Patches.merge(current, RequestBodies.jsonPatch(request, SubmodelElement.class,
                    "SubmodelElement").tree());
            case METADATA -> Patches.withMetadata(current, RequestBodies.json(request, SubmodelElement.class,
                    "SubmodelElement metadata"));
            case VALUE -> {
                if (current instanceof Operation || current instanceof Capability) {
                    throw new BadRequestException("Submodel element '" + path + "' is an "
                            + (current instanceof Operation ? "Operation" : "Capability")
                            + " and has no ValueOnly representation");
                }
                var values = RequestBodies.valueOnly(request);
                try {
                    yield valueOnly.applyValues(current, values);
                } catch (ValueOnlyMappingException e) {
                    throw new BadRequestException("The ValueOnly body does not fit submodel element '" + path
                            + "': " + e.getMessage(), e);
                }
            }
            default -> throw unexpected(route, "PATCH");
        };
        if (!listItem) {
            requireSameIdShort(path, patched.getIdShort());
        }
        IdShortRules.requireStrict(patched, listItem);
        provider.putSubmodelElement(id, path, patched, ctx);
        return AasResponse.builder(204).build();
    }

    private AasResponse deleteElement(Route route, IdShortPath path, RequestContext ctx) {
        var id = route.submodelId();
        if (!writable(id).deleteSubmodelElement(id, path, ctx)) {
            throw elementNotFound(id, path);
        }
        return AasResponse.builder(204).build();
    }

    /**
     * 204, or 201 with {@code Location} and the written body if the provider created the resource and
     * {@link #createdAllowed} holds.
     */
    private AasResponse put(Route route, PutResult result, byte[] body, AasRequest request, RequestContext ctx) {
        if (result == PutResult.CREATED && createdAllowed(route, endpoint.apiVersion())) {
            return AasResponse.builder(201).header(AasResponse.CONTENT_TYPE, AasResponse.APPLICATION_JSON)
                    .header("Location", Locations.requestUrl(ctx, request.rawPath())).body(body).build();
        }
        return AasResponse.builder(204).build();
    }

    /**
     * Whether the YAML of the version defines 201 for a {@code PUT} of this path. V3.0 defines none. From V3.1:
     * {@code PUT /submodels/{id}} and {@code /shells/{aasId}/submodels/{id}} have it, {@code PUT /aas/submodels/{id}}
     * does not (V3.1 and V3.2 list 204 only); element {@code PUT}s have it in every scope.
     */
    static boolean createdAllowed(Route route, ApiVersion version) {
        if (!version.isAtLeast(ApiVersion.V3_1)) {
            return false;
        }
        return route.kind() != RouteKind.SUBMODEL
                || route.scope() != Route.Scope.AAS;
    }

    private void requireParent(String id, IdShortPath path, RequestContext ctx) {
        var segments = path.segments();
        if (segments.size() == 1) {
            resolver.submodel(id, ctx).orElseThrow(() -> submodelNotFound(id));
            return;
        }
        var parent = new IdShortPath(segments.subList(0, segments.size() - 1));
        resolver.element(id, parent, ctx).orElseThrow(() -> elementNotFound(id, parent));
    }

    static String requireId(String id) {
        if (id == null || id.isBlank()) {
            throw new BadRequestException("The body has no id");
        }
        return id;
    }

    static void requireSameId(String pathId, String bodyId) {
        if (!pathId.equals(requireId(bodyId))) {
            throw new BadRequestException("The id of the body ('" + bodyId + "') differs from the id of the path ('"
                    + pathId + "')");
        }
    }

    private static void requireSameIdShort(IdShortPath path, String idShort) {
        var expected = ((IdShortPath.Key) path.segments().getLast()).idShort();
        if (!expected.equals(idShort)) {
            throw new BadRequestException("The idShort of the body ('" + idShort + "') differs from the last idShort"
                    + " of the path ('" + expected + "')");
        }
    }

    private static IllegalStateException unexpected(Route route, String method) {
        return new IllegalStateException("Not a submodel write: " + route.describe(method));
    }

    static NotFoundException submodelNotFound(String id) {
        return new NotFoundException("Submodel '" + id + "' not found");
    }

    static NotFoundException elementNotFound(String id, IdShortPath path) {
        return new NotFoundException("Submodel element '" + path + "' not found in submodel '" + id + "'");
    }
}
