package org.eclipse.slm.aas.clients.submodelservice;

import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodel;

/** Test fixtures: aas4j objects and the JSON a server sends for them. */
final class Submodels {

    static final String SUBMODEL_ID = "urn:x:sm:1";

    private Submodels() {
    }

    static Property property(String idShort, String value) {
        return new DefaultProperty.Builder().idShort(idShort).valueType(DataTypeDefXsd.INT).value(value).build();
    }

    static Submodel submodel(String id, String idShort) {
        return new DefaultSubmodel.Builder().id(id).idShort(idShort)
                .submodelElements(property("Temp", "21"))
                .build();
    }

    static String submodelJson(String id, String idShort) {
        return """
                {"modelType":"Submodel","id":"%s","idShort":"%s","submodelElements":[%s]}"""
                .formatted(id, idShort, propertyJson("Temp", "21"));
    }

    static String propertyJson(String idShort, String value) {
        return """
                {"modelType":"Property","idShort":"%s","valueType":"xs:int","value":"%s"}""".formatted(idShort, value);
    }

    static String referenceJson(String... keyValues) {
        var keys = new StringBuilder();
        var types = new String[] {"Submodel", "Property", "Property", "Property"};
        for (int i = 0; i < keyValues.length; i++) {
            if (i > 0) {
                keys.append(',');
            }
            keys.append("{\"type\":\"").append(types[Math.min(i, types.length - 1)])
                    .append("\",\"value\":\"").append(keyValues[i]).append("\"}");
        }
        return "{\"type\":\"ModelReference\",\"keys\":[" + keys + "]}";
    }
}
