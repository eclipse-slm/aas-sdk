package org.eclipse.slm.aas.submodeltemplates.aid;

import org.eclipse.digitaltwin.aas4j.v3.model.Qualifier;

import java.net.URI;
import java.util.List;
import java.util.Optional;

/**
 * An interface read by {@link AidReader}.
 *
 * @param idShort                  idShort of the interface collection
 * @param title                    the interface's {@code title}, {@code null} if missing
 * @param supplementalSemanticIds  the interface's supplemental semantic ids: protocol binding, Thing Description and
 *                                 purposes
 * @param base                     the interface's {@code base}
 * @param contentType              the content type of {@code EndpointMetadata}, {@code null} if missing
 * @param securitySchemes          idShorts of the security definitions the {@code security} list refers to, e.g.
 *                                 {@code nosec_sc}
 * @param hrefs                    the {@code href}s of the interaction forms, in document order
 * @param qualifiers               qualifiers of the interface collection
 * @param dataPoints               the data points (property affordances) of the interface, as built from
 *                                 {@link AidDataPoint}; the HTTP {@code endpoint} form is not one
 */
public record AidInterface(String idShort, String title, List<String> supplementalSemanticIds, String base,
                           String contentType, List<String> securitySchemes, List<String> hrefs,
                           List<Qualifier> qualifiers, List<AidDataPoint> dataPoints) {

    /** An interface without data points. */
    public AidInterface(String idShort, String title, List<String> supplementalSemanticIds, String base,
                        String contentType, List<String> securitySchemes, List<String> hrefs,
                        List<Qualifier> qualifiers) {
        this(idShort, title, supplementalSemanticIds, base, contentType, securitySchemes, hrefs, qualifiers, List.of());
    }

    public boolean hasSupplementalSemanticId(String iri) {
        return supplementalSemanticIds.contains(iri);
    }

    /** {@link #base} as URI, empty if it is not a valid absolute URI. */
    public Optional<URI> baseUri() {
        try {
            var uri = new URI(base);
            return uri.isAbsolute() ? Optional.of(uri) : Optional.empty();
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    /** The value of the first qualifier of this type. */
    public Optional<String> qualifierValue(String type) {
        return qualifiers.stream().filter(q -> type.equals(q.getType())).map(Qualifier::getValue).findFirst();
    }
}
