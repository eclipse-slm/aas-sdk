package org.eclipse.slm.aas.server.core.internal.handler;

import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.error.ConflictException;
import org.eclipse.slm.aas.server.core.error.NotFoundException;
import org.eclipse.slm.aas.server.core.error.NotImplementedException;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.internal.json.AasServerJson;
import org.eclipse.slm.aas.server.core.internal.routing.ConceptDescriptionResolver;
import org.eclipse.slm.aas.server.core.internal.routing.Route;
import org.eclipse.slm.aas.server.core.internal.routing.RouteKind;
import org.eclipse.slm.aas.server.core.provider.ConceptDescriptionProvider;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.provider.PutResult;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.WritableConceptDescriptionProvider;

/**
 * The writes of the Concept Description Repository full profile through
 * {@link WritableConceptDescriptionProvider}: {@code POST /concept-descriptions} (201, 409 for an existing id, 400
 * for an id no provider handles), {@code PUT /concept-descriptions/{id}} (204, or 201 if created on V3.1+; 400 if
 * the ids differ) and {@code DELETE} (204). A read-only provider answers 501.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class ConceptDescriptionWrites {

    private final AasEndpoint endpoint;
    private final ConceptDescriptionResolver resolver;
    private final AasServerJson json = AasServerJson.shared();

    public ConceptDescriptionWrites(AasEndpoint endpoint, ConceptDescriptionResolver resolver) {
        this.endpoint = endpoint;
        this.resolver = resolver;
    }

    public AasResponse write(Route route, String method, AasRequest request, RequestContext ctx) {
        if (route.kind() == RouteKind.CONCEPT_DESCRIPTIONS) {
            return create(request, ctx);
        }
        var id = route.conceptDescriptionId();
        var writable = writable(resolver.providerFor(id).orElseThrow(() -> notFound(id)), id);
        if (method.equals("DELETE")) {
            if (!writable.deleteConceptDescription(id, ctx)) {
                throw notFound(id);
            }
            return AasResponse.builder(204).build();
        }
        var conceptDescription = read(request);
        SubmodelWrites.requireSameId(id, conceptDescription.getId());
        var result = writable.putConceptDescription(id, conceptDescription, ctx);
        if (result == PutResult.CREATED && endpoint.apiVersion().isAtLeast(ApiVersion.V3_1)) {
            return AasResponse.builder(201).header(AasResponse.CONTENT_TYPE, AasResponse.APPLICATION_JSON)
                    .header("Location", Locations.requestUrl(ctx, request.rawPath()))
                    .body(json.write(conceptDescription, ConceptDescription.class)).build();
        }
        return AasResponse.builder(204).build();
    }

    private AasResponse create(AasRequest request, RequestContext ctx) {
        var conceptDescription = read(request);
        var id = SubmodelWrites.requireId(conceptDescription.getId());
        var writable = writable(resolver.providerFor(id).orElseThrow(() -> new BadRequestException(
                "No concept description provider of this endpoint handles the id '" + id + "'")), id);
        if (writable.getConceptDescription(id, ctx).isPresent()) {
            throw new ConflictException("Concept description '" + id + "' already exists");
        }
        var created = writable.createConceptDescription(conceptDescription, ctx);
        return AasResponse.builder(201).header(AasResponse.CONTENT_TYPE, AasResponse.APPLICATION_JSON)
                .header("Location", endpoint.conceptDescriptionUrl(ctx, id))
                .body(json.write(created == null ? conceptDescription : created, ConceptDescription.class)).build();
    }

    private static ConceptDescription read(AasRequest request) {
        var conceptDescription = RequestBodies.json(request, ConceptDescription.class, "ConceptDescription");
        if (conceptDescription.getIdShort() != null && !IdShortPath.isStrictIdShort(conceptDescription.getIdShort())) {
            throw new BadRequestException("Invalid idShort '" + conceptDescription.getIdShort()
                    + "': expected [A-Za-z][A-Za-z0-9_-]*");
        }
        return conceptDescription;
    }

    private static WritableConceptDescriptionProvider writable(ConceptDescriptionProvider provider, String id) {
        if (!(provider instanceof WritableConceptDescriptionProvider writable)) {
            throw new NotImplementedException("Concept description '" + id + "' is read-only: its provider does not"
                    + " implement WritableConceptDescriptionProvider");
        }
        return writable;
    }

    private static NotFoundException notFound(String id) {
        return new NotFoundException("Concept description '" + id + "' not found");
    }
}
