package org.eclipse.slm.aas.submodeltemplates.aid;

/**
 * Semantic ids of the IDTA submodel template Asset Interfaces Description (AID, IDTA 02017) version 1.2, as far as
 * {@link AidSubmodelBuilder} and {@link AidReader} use them.
 *
 * <p>In version 1.2 only the submodel carries {@code /1/2/}; the ids of its elements stay at {@code /1/0/}, as in the
 * published template.
 */
public final class AidSemantics {

    /** The submodel of version 1.2. */
    public static final String SUBMODEL = "https://admin-shell.io/idta/AssetInterfacesDescription/1/2/Submodel";

    private static final String AID_1_0 = "https://admin-shell.io/idta/AssetInterfacesDescription/1/0/";
    public static final String INTERFACE = AID_1_0 + "Interface";
    public static final String ENDPOINT_METADATA = AID_1_0 + "EndpointMetadata";
    public static final String INTERACTION_METADATA = AID_1_0 + "InteractionMetadata";
    public static final String PROPERTY_DEFINITION = AID_1_0 + "PropertyDefinition";

    private static final String TD = "https://www.w3.org/2019/wot/td#";
    /** Supplemental semantic id of every interface: the interface is a WoT Thing Description. */
    public static final String THING_DESCRIPTION = "https://www.w3.org/2019/wot/td";
    public static final String TITLE = TD + "title";
    public static final String BASE = TD + "baseURI";
    public static final String SECURITY = TD + "hasSecurityConfiguration";
    public static final String SECURITY_DEFINITIONS = TD + "definesSecurityScheme";
    public static final String INTERACTION_AFFORDANCE = TD + "InteractionAffordance";
    public static final String PROPERTY_AFFORDANCE = TD + "PropertyAffordance";
    public static final String NAME = TD + "name";
    public static final String FORMS = TD + "hasForm";

    private static final String HYPERMEDIA = "https://www.w3.org/2019/wot/hypermedia#";
    public static final String CONTENT_TYPE = HYPERMEDIA + "forContentType";
    public static final String HREF = HYPERMEDIA + "hasTarget";

    public static final String HTTP_METHOD_NAME = "http://www.w3.org/2011/http#methodName";

    private static final String SECURITY_VOCABULARY = "https://www.w3.org/2019/wot/security#";
    public static final String SECURITY_SCHEME = SECURITY_VOCABULARY + "SecurityScheme";
    public static final String NO_SECURITY_SCHEME = SECURITY_VOCABULARY + "NoSecurityScheme";
    public static final String BASIC_SECURITY_SCHEME = SECURITY_VOCABULARY + "BasicSecurityScheme";
    public static final String BEARER_SECURITY_SCHEME = SECURITY_VOCABULARY + "BearerSecurityScheme";

    /** Protocol bindings, used as supplemental semantic ids of an interface. */
    public static final String PROTOCOL_HTTP = "http://www.w3.org/2011/http";
    public static final String PROTOCOL_MQTT = "http://www.w3.org/2011/mqtt";
    public static final String PROTOCOL_MODBUS = "http://www.w3.org/2011/modbus";
    public static final String PROTOCOL_OPCUA = "http://opcfoundation.org/UA/WoT-Binding/";
    /** Plain TCP (a text or binary protocol on a socket); the AID standard has no binding for it. */
    public static final String PROTOCOL_TCP = "https://eclipse.dev/slm/aas/aid/binding/tcp";
    /** Unit of a data point (property affordance), idShort {@code unit} in the template. */
    public static final String UNIT = "https://schema.org/unitCode";
    /** Data type of a data point (property affordance). */
    public static final String DATA_TYPE = "https://www.w3.org/1999/02/22-rdf-syntax-ns#type";
    /**
     * Qualifier type that marks a data point as writable. AID 1.1 only describes reading and observing, so this is an
     * SLM extension that stays outside the template elements.
     */
    public static final String WRITABLE_QUALIFIER = "SLM/Writable";

    private AidSemantics() {
    }
}
