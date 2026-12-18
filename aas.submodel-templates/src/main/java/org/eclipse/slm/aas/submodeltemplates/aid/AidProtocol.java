package org.eclipse.slm.aas.submodeltemplates.aid;

/**
 * The protocols {@link AidSubmodelBuilder} can describe: the URI scheme of the interface's {@code base} and the
 * protocol binding added to its supplemental semantic ids.
 */
public enum AidProtocol {
    HTTP("http", AidSemantics.PROTOCOL_HTTP),
    HTTPS("https", AidSemantics.PROTOCOL_HTTP),
    MQTT("mqtt", AidSemantics.PROTOCOL_MQTT),
    MQTTS("mqtts", AidSemantics.PROTOCOL_MQTT),
    MODBUS_TCP("modbus+tcp", AidSemantics.PROTOCOL_MODBUS),
    OPCUA("opc.tcp", AidSemantics.PROTOCOL_OPCUA),
    TCP("tcp", AidSemantics.PROTOCOL_TCP);

    private final String uriScheme;
    private final String bindingIri;

    AidProtocol(String uriScheme, String bindingIri) {
        this.uriScheme = uriScheme;
        this.bindingIri = bindingIri;
    }

    /** The scheme of the interface's {@code base}, e.g. {@code modbus+tcp}. */
    public String uriScheme() {
        return uriScheme;
    }

    /** The protocol binding, e.g. {@value AidSemantics#PROTOCOL_HTTP} for HTTP and HTTPS. */
    public String bindingIri() {
        return bindingIri;
    }

    /** Whether the interface is described with HTTP forms ({@code href}, {@code htv_methodName}). */
    public boolean isHttp() {
        return this == HTTP || this == HTTPS;
    }
}
