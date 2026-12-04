package org.eclipse.slm.aas.clients.shellrepository;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetKind;
import org.eclipse.digitaltwin.aas4j.v3.model.SpecificAssetId;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSpecificAssetId;

/** Test fixtures: aas4j objects and the JSON a server sends for them. */
final class Shells {

    static final String SHELL_ID = "urn:x:aas:1";
    /** Base64URL of {@link #SHELL_ID}, without padding. */
    static final String SHELL_ID_B64 = "dXJuOng6YWFzOjE";
    static final String SUBMODEL_ID = "urn:x:sm:1";
    /** Base64URL of {@link #SUBMODEL_ID}, without padding. */
    static final String SUBMODEL_ID_B64 = "dXJuOng6c206MQ";
    /** Base64URL of {@code {"name":"serial","value":"sn-1"}}. */
    static final String SERIAL_B64 = "eyJuYW1lIjoic2VyaWFsIiwidmFsdWUiOiJzbi0xIn0";
    /** Base64URL of {@code {"name":"globalAssetId","value":"urn:x:asset:1"}}. */
    static final String GLOBAL_B64 = "eyJuYW1lIjoiZ2xvYmFsQXNzZXRJZCIsInZhbHVlIjoidXJuOng6YXNzZXQ6MSJ9";

    private Shells() {
    }

    static AssetAdministrationShell shell(String id, String idShort) {
        return new DefaultAssetAdministrationShell.Builder().id(id).idShort(idShort)
                .assetInformation(new DefaultAssetInformation.Builder().assetKind(AssetKind.INSTANCE)
                        .globalAssetId("urn:x:asset:1").build())
                .build();
    }

    static String shellJson(String id, String idShort) {
        return """
                {"modelType":"AssetAdministrationShell","id":"%s","idShort":"%s",
                 "assetInformation":{"assetKind":"Instance","globalAssetId":"urn:x:asset:1"}}""".formatted(id, idShort);
    }

    static SpecificAssetId assetId(String name, String value) {
        return new DefaultSpecificAssetId.Builder().name(name).value(value).build();
    }

    static String page(String cursor, String... items) {
        var metadata = cursor == null ? "{}" : "{\"cursor\":\"" + cursor + "\"}";
        return "{\"paging_metadata\":" + metadata + ",\"result\":[" + String.join(",", items) + "]}";
    }
}
