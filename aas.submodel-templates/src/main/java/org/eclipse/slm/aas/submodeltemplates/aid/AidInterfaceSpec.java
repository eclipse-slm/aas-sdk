package org.eclipse.slm.aas.submodeltemplates.aid;

import org.eclipse.digitaltwin.aas4j.v3.model.Qualifier;

import java.util.List;
import java.util.Objects;

/**
 * One interface for {@link AidSubmodelBuilder}.
 *
 * @param idShort       idShort of the interface collection, unique within the submodel
 * @param title         the interface's {@code title}, e.g. the name of the service
 * @param protocol      protocol of the interface
 * @param host          host name or IP address; an IPv6 address is put in brackets in {@code base}
 * @param port          port, 1 to 65535
 * @param path          path below {@code base} that the HTTP form targets ({@code href}), starting with {@code /};
 *                      {@code null} for none. Only for HTTP and HTTPS.
 * @param contentType   content type of the interface, {@code null} for none
 * @param purposeIris   further supplemental semantic ids that say what the interface is for
 * @param security      the security scheme of the interface
 * @param qualifiers    qualifiers of the interface collection, e.g. its source
 * @param dataPoints    values that can be read or written at the interface, empty for none
 */
public record AidInterfaceSpec(String idShort, String title, AidProtocol protocol, String host, int port, String path,
                               String contentType, List<String> purposeIris, AidSecurityScheme security,
                               List<Qualifier> qualifiers, List<AidDataPoint> dataPoints) {

    public AidInterfaceSpec {
        Objects.requireNonNull(idShort, "idShort");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(protocol, "protocol");
        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(security, "security");
        if (host.isBlank()) {
            throw new IllegalArgumentException("host must not be blank");
        }
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("port must be between 1 and 65535: " + port);
        }
        if (path != null && !protocol.isHttp()) {
            throw new IllegalArgumentException("path is only allowed for HTTP and HTTPS");
        }
        if (path != null && !path.startsWith("/")) {
            throw new IllegalArgumentException("path must start with '/': " + path);
        }
        purposeIris = purposeIris == null ? List.of() : List.copyOf(purposeIris);
        qualifiers = qualifiers == null ? List.of() : List.copyOf(qualifiers);
        dataPoints = dataPoints == null ? List.of() : List.copyOf(dataPoints);
        var ids = new java.util.HashSet<String>();
        for (var dataPoint : dataPoints) {
            if (!ids.add(dataPoint.idShort())) {
                throw new IllegalArgumentException("Duplicate data point idShort: " + dataPoint.idShort());
            }
            if (path != null && AidSubmodelBuilder.ENDPOINT_PROPERTY_ID_SHORT.equals(dataPoint.idShort())) {
                throw new IllegalArgumentException("Data point idShort is reserved: " + dataPoint.idShort());
            }
        }
    }

    /** An interface without data points. */
    public AidInterfaceSpec(String idShort, String title, AidProtocol protocol, String host, int port, String path,
                            String contentType, List<String> purposeIris, AidSecurityScheme security,
                            List<Qualifier> qualifiers) {
        this(idShort, title, protocol, host, port, path, contentType, purposeIris, security, qualifiers, List.of());
    }

    /** The interface's {@code base}: scheme, host and port, e.g. {@code http://[fd00::1]:9100}. */
    public String base() {
        var h = host.contains(":") && !host.startsWith("[") ? "[" + host + "]" : host;
        return protocol.uriScheme() + "://" + h + ":" + port;
    }
}
