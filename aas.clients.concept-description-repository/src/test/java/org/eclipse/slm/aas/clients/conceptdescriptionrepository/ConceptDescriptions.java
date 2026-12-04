package org.eclipse.slm.aas.clients.conceptdescriptionrepository;

import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultConceptDescription;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultKey;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference;

/** Test fixtures: aas4j objects and the JSON a server sends for them. */
final class ConceptDescriptions {

    static final String CD_ID = "urn:x:cd:1";
    /** Base64URL of {@link #CD_ID}, without padding. */
    static final String CD_ID_B64 = "dXJuOng6Y2Q6MQ";
    static final String CD_ID_2 = "urn:x:cd:2";
    /** Base64URL of {@link #CD_ID_2}, without padding. */
    static final String CD_ID_2_B64 = "dXJuOng6Y2Q6Mg";
    static final String ECLASS_IRDI = "0173-1#02-AAA123#001";
    static final String IEC61360 = "https://admin-shell.io/DataSpecificationTemplates/DataSpecificationIEC61360/3/0";

    private ConceptDescriptions() {
    }

    static Reference globalReference(String value) {
        return new DefaultReference.Builder().type(ReferenceTypes.EXTERNAL_REFERENCE)
                .keys(new DefaultKey.Builder().type(KeyTypes.GLOBAL_REFERENCE).value(value).build())
                .build();
    }

    static ConceptDescription conceptDescription(String id, String idShort) {
        return new DefaultConceptDescription.Builder().id(id).idShort(idShort)
                .isCaseOf(globalReference(ECLASS_IRDI))
                .build();
    }

    static String conceptDescriptionJson(String id, String idShort) {
        return """
                {"modelType":"ConceptDescription","id":"%s","idShort":"%s","isCaseOf":[
                 {"type":"ExternalReference","keys":[{"type":"GlobalReference","value":"%s"}]}]}"""
                .formatted(id, idShort, ECLASS_IRDI);
    }

    static String page(String cursor, String... items) {
        var metadata = cursor == null ? "{}" : "{\"cursor\":\"" + cursor + "\"}";
        return "{\"paging_metadata\":" + metadata + ",\"result\":[" + String.join(",", items) + "]}";
    }
}
