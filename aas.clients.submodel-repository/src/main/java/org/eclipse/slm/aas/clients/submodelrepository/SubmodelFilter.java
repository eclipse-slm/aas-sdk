package org.eclipse.slm.aas.clients.submodelrepository;

/**
 * Filter of {@code GET /submodels} and its {@code $metadata}, {@code $value}, {@code $reference} and {@code $path}
 * variants. {@code null} components are not sent.
 *
 * <pre>{@code
 * var filter = SubmodelFilter.none().withSemanticId("https://admin-shell.io/idta/nameplate/3/0/Nameplate");
 * }</pre>
 *
 * @param semanticId only submodels with this semantic id, given as the raw key value (e.g. an IRI); the client
 *                   Base64URL-encodes it. Servers compare it with the keys of the submodel's {@code semanticId}
 *                   (BaSyx milestone-15 matches any key). {@code null} for all
 * @param idShort    only submodels with this idShort, or {@code null} for all (BaSyx milestone-15 ignores it)
 */
public record SubmodelFilter(String semanticId, String idShort) {

    public SubmodelFilter {
        if (semanticId != null && semanticId.isBlank()) {
            throw new IllegalArgumentException("semanticId must not be blank");
        }
        if (idShort != null && idShort.isBlank()) {
            throw new IllegalArgumentException("idShort must not be blank");
        }
    }

    /** No filter: all submodels. */
    public static SubmodelFilter none() {
        return new SubmodelFilter(null, null);
    }

    /** Returns a copy with the given (raw) semantic id. */
    public SubmodelFilter withSemanticId(String semanticId) {
        return new SubmodelFilter(semanticId, idShort);
    }

    /** Returns a copy with the given idShort. */
    public SubmodelFilter withIdShort(String idShort) {
        return new SubmodelFilter(semanticId, idShort);
    }
}
