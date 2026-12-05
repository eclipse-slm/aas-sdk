package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.slm.aas.server.core.error.NotFoundException;
import org.eclipse.slm.aas.server.core.internal.model.SubmodelEdits;

/**
 * The write capability of a {@link SubmodelProvider}: {@code POST /submodels}, {@code PUT}, {@code PATCH} and
 * {@code DELETE} of submodels and elements, including {@code PATCH …/$metadata} and {@code PATCH …/$value}, element
 * {@code POST} below a path, and {@code PUT}/{@code DELETE …/attachment} of {@code Blob} elements. Without it, these
 * requests answer 501 for the provider's submodels. The SDK detects the capability per provider
 * ({@code instanceof}), so an endpoint may mix writable and read-only providers.
 *
 * <p><b>Granularity.</b> Only {@link #putSubmodel} and {@link #deleteSubmodel} are abstract. Every other write has a
 * default that reads the submodel with {@link #getSubmodel}, changes a copy and writes it back with
 * {@link #putSubmodel}; {@code PATCH} requests are turned into a {@code PUT} of the patched submodel or element by
 * the SDK. The defaults are <b>not atomic</b>: two concurrent writes to the same submodel can lose one of them. A
 * provider with concurrent writers overrides the element methods (or makes {@link #putSubmodel} check a version) and
 * writes to its store directly.
 *
 * <p><b>Checks done by the SDK</b> before a method is called: the ids of the path and of the body agree (400), the
 * idShort path of the request and every idShort of the written elements follow the specification's rule
 * {@code [A-Za-z][A-Za-z0-9_-]*} (400), a {@code POST} of an existing id or idShort is refused (409), the parent of a
 * new element exists (404). {@code level} on writes is accepted and has no effect; {@code extent} is refused (400).
 * The SDK never modifies the objects it passes; the provider may keep them.
 *
 * <p><b>Implementation note.</b> The element defaults delegate to {@code internal.model.SubmodelEdits} of this
 * artifact. That is deliberate: the SDK runs the same edit as a dry run before {@link #createSubmodelElement}, so
 * that every provider answers 404, 409 and 400 alike; one implementation keeps the defaults and the checks equal.
 * The helper is internal only in the sense that applications must not call it; it is part of this artifact and
 * versioned with this interface.
 */
public interface WritableSubmodelProvider extends SubmodelProvider {

    /**
     * {@code PUT /submodels/{id}} (also of the superpaths) and the target of the default element writes: stores the
     * submodel under its id, replacing an existing one.
     *
     * @return {@link PutResult#CREATED} if the submodel did not exist, otherwise {@link PutResult#REPLACED}
     * @throws NotFoundException if the submodel does not exist and the provider does not create submodels on
     *                           {@code PUT}
     */
    PutResult putSubmodel(String submodelId, Submodel submodel, RequestContext ctx);

    /**
     * {@code DELETE /submodels/{id}}.
     *
     * @return {@code false} if the submodel did not exist (answered with 404)
     */
    boolean deleteSubmodel(String submodelId, RequestContext ctx);

    /**
     * {@code POST /submodels}: stores a new submodel. The SDK has checked that no submodel with this id exists.
     * Default: {@link #putSubmodel}.
     *
     * @return the submodel as stored; answered with 201 and a {@code Location} header
     */
    default Submodel createSubmodel(Submodel submodel, RequestContext ctx) {
        putSubmodel(submodel.getId(), submodel, ctx);
        return submodel;
    }

    /**
     * {@code POST …/submodel-elements} ({@code parent == null}) and {@code POST …/submodel-elements/{idShortPath}}:
     * adds an element to the submodel or to the collection, list, entity or annotated relationship at
     * {@code parent}. Items of a list are appended. Default: read, add to a copy, {@link #putSubmodel}.
     *
     * @param parent the container, or {@code null} for a top-level element
     * @return the path of the new element (for a list item its index), for the {@code Location} header
     */
    default IdShortPath createSubmodelElement(String submodelId, IdShortPath parent, SubmodelElement element,
                                              RequestContext ctx) {
        var submodel = getSubmodel(submodelId, ctx).orElseThrow(() ->
                new NotFoundException("Submodel '" + submodelId + "' not found"));
        var edit = SubmodelEdits.insert(submodel, parent, element);
        putSubmodel(submodelId, edit.submodel(), ctx);
        return edit.path();
    }

    /**
     * {@code PUT …/submodel-elements/{idShortPath}}, and the target of element {@code PATCH} requests: replaces the
     * element, or adds it if its parent exists and it does not (keyed paths only; a list index must exist). Default:
     * read, replace in a copy, {@link #putSubmodel}.
     *
     * @return {@link PutResult#CREATED} if the element was added, otherwise {@link PutResult#REPLACED}
     */
    default PutResult putSubmodelElement(String submodelId, IdShortPath path, SubmodelElement element,
                                         RequestContext ctx) {
        var submodel = getSubmodel(submodelId, ctx).orElseThrow(() ->
                new NotFoundException("Submodel '" + submodelId + "' not found"));
        var edit = SubmodelEdits.replace(submodel, path, element);
        putSubmodel(submodelId, edit.submodel(), ctx);
        return edit.result();
    }

    /**
     * {@code DELETE …/submodel-elements/{idShortPath}}. Default: read, remove from a copy, {@link #putSubmodel}.
     *
     * @return {@code false} if the submodel or the element does not exist (answered with 404)
     */
    default boolean deleteSubmodelElement(String submodelId, IdShortPath path, RequestContext ctx) {
        var submodel = getSubmodel(submodelId, ctx);
        if (submodel.isEmpty()) {
            return false;
        }
        var edited = SubmodelEdits.remove(submodel.get(), path);
        if (edited.isEmpty()) {
            return false;
        }
        putSubmodel(submodelId, edited.get(), ctx);
        return true;
    }
}
