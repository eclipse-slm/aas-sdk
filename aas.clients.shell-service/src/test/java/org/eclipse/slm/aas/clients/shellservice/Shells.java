package org.eclipse.slm.aas.clients.shellservice;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetKind;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultKey;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference;

/** Test fixtures: aas4j objects and the JSON a server sends for them. */
final class Shells {

    static final String SHELL_ID = "urn:x:aas:1";
    static final String SUBMODEL_ID = "urn:x:sm:1";
    /** Base64URL of {@link #SUBMODEL_ID}, without padding. */
    static final String SUBMODEL_ID_B64 = "dXJuOng6c206MQ";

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
                 "assetInformation":{"assetKind":"Instance","globalAssetId":"urn:x:asset:1"},
                 "submodels":[%s]}""".formatted(id, idShort, submodelReferenceJson(SUBMODEL_ID));
    }

    static Reference submodelReference(String submodelId) {
        return new DefaultReference.Builder().type(ReferenceTypes.MODEL_REFERENCE)
                .keys(new DefaultKey.Builder().type(KeyTypes.SUBMODEL).value(submodelId).build())
                .build();
    }

    static String submodelReferenceJson(String submodelId) {
        return """
                {"type":"ModelReference","keys":[{"type":"Submodel","value":"%s"}]}""".formatted(submodelId);
    }
}
