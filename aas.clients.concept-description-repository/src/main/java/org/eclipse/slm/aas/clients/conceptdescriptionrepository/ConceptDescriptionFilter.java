package org.eclipse.slm.aas.clients.conceptdescriptionrepository;

import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.slm.aas.clients.core.http.IdEncoder;

/**
 * Filter of {@code GET /concept-descriptions}. {@code null} components are not sent. References are sent as the
 * Base64URL of their JSON serialization, the form the spec ("UTF8-BASE64-URL-encoded") and BaSyx expect; they are
 * validated (type and at least one key) when the filter is created. The filter keeps the given aas4j
 * {@link Reference} objects, which are mutable: they are encoded when a request is sent, so changing a reference
 * after creating the filter changes what later requests send (and may make them fail validation).
 *
 * <pre>{@code
 * var filter = ConceptDescriptionFilter.none().withIsCaseOf(eclassReference);
 * }</pre>
 *
 * <p>BaSyx milestone-15 accepts only one of the three criteria per request and answers 400 to a combination.
 *
 * @param idShort              only concept descriptions with this idShort, or {@code null} for all
 * @param isCaseOf             only concept descriptions with this reference in {@code isCaseOf}, or {@code null}
 * @param dataSpecificationRef only concept descriptions with an embedded data specification with this reference
 *                             (e.g. IEC 61360), or {@code null}
 */
public record ConceptDescriptionFilter(String idShort, Reference isCaseOf, Reference dataSpecificationRef) {

    public ConceptDescriptionFilter {
        if (idShort != null && idShort.isBlank()) {
            throw new IllegalArgumentException("idShort must not be blank");
        }
        if (isCaseOf != null) {
            IdEncoder.encodeReference(isCaseOf);
        }
        if (dataSpecificationRef != null) {
            IdEncoder.encodeReference(dataSpecificationRef);
        }
    }

    /** No filter: all concept descriptions. */
    public static ConceptDescriptionFilter none() {
        return new ConceptDescriptionFilter(null, null, null);
    }

    /** Returns a copy with the given idShort. */
    public ConceptDescriptionFilter withIdShort(String idShort) {
        return new ConceptDescriptionFilter(idShort, isCaseOf, dataSpecificationRef);
    }

    /** Returns a copy with the given {@code isCaseOf} reference. */
    public ConceptDescriptionFilter withIsCaseOf(Reference isCaseOf) {
        return new ConceptDescriptionFilter(idShort, isCaseOf, dataSpecificationRef);
    }

    /** Returns a copy with the given data specification reference. */
    public ConceptDescriptionFilter withDataSpecificationRef(Reference dataSpecificationRef) {
        return new ConceptDescriptionFilter(idShort, isCaseOf, dataSpecificationRef);
    }
}
