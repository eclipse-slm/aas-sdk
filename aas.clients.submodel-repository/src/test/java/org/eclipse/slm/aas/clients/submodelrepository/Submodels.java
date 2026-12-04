package org.eclipse.slm.aas.clients.submodelrepository;

import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodel;

/** Test fixtures: aas4j objects and the JSON a server sends for them. */
final class Submodels {

    static final String SUBMODEL_ID = "urn:x:sm:1";
    /** Base64URL of {@link #SUBMODEL_ID}, without padding. */
    static final String SUBMODEL_ID_B64 = "dXJuOng6c206MQ";
    static final String SEMANTIC_ID = "urn:x:sem:1";
    /** Base64URL of {@link #SEMANTIC_ID}, without padding. */
    static final String SEMANTIC_ID_B64 = "dXJuOng6c2VtOjE";

    private Submodels() {
    }

    static Submodel submodel(String id, String idShort) {
        return new DefaultSubmodel.Builder().id(id).idShort(idShort)
                .submodelElements(new DefaultProperty.Builder().idShort("Temp").valueType(DataTypeDefXsd.INT)
                        .value("21").build())
                .build();
    }

    static String submodelJson(String id, String idShort) {
        return """
                {"modelType":"Submodel","id":"%s","idShort":"%s","submodelElements":[
                 {"modelType":"Property","idShort":"Temp","valueType":"xs:int","value":"21"}]}"""
                .formatted(id, idShort);
    }

    static String page(String cursor, String... items) {
        var metadata = cursor == null ? "{}" : "{\"cursor\":\"" + cursor + "\"}";
        return "{\"paging_metadata\":" + metadata + ",\"result\":[" + String.join(",", items) + "]}";
    }
}
