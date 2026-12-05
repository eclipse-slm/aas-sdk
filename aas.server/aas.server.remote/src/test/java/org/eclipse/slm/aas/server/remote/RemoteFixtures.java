package org.eclipse.slm.aas.server.remote;

import com.fasterxml.jackson.core.JsonProcessingException;
import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultEndpoint;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultKey;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperation;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationVariable;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProtocolInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodel;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodelDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodelElementCollection;
import org.eclipse.slm.aas.core.json.AasJson;

import java.util.List;

/** Submodels, descriptors and their JSON for the tests of this module. */
public final class RemoteFixtures {

    private RemoteFixtures() {
    }

    /** A submodel with {@code Nameplate.Serial} and an operation {@code Echo} (input and output {@code text}). */
    public static Submodel submodel(String id) {
        return new DefaultSubmodel.Builder().id(id).idShort("Remote")
                .semanticId(new DefaultReference.Builder().type(ReferenceTypes.EXTERNAL_REFERENCE)
                        .keys(List.of(new DefaultKey.Builder().type(KeyTypes.GLOBAL_REFERENCE)
                                .value("urn:test:semantic:remote").build())).build())
                .submodelElements(List.of(
                        new DefaultSubmodelElementCollection.Builder().idShort("Nameplate")
                                .value(List.of(property("Serial", "SN-1"))).build(),
                        new DefaultOperation.Builder().idShort("Echo")
                                .inputVariables(List.of(new DefaultOperationVariable.Builder()
                                        .value(property("text", null)).build()))
                                .outputVariables(List.of(new DefaultOperationVariable.Builder()
                                        .value(property("text", null)).build()))
                                .build()))
                .build();
    }

    public static DefaultProperty property(String idShort, String value) {
        return new DefaultProperty.Builder().idShort(idShort).valueType(DataTypeDefXsd.STRING).value(value).build();
    }

    /** A submodel descriptor with one {@code SUBMODEL-3.0} endpoint. */
    public static SubmodelDescriptor descriptor(String id, String href) {
        return new DefaultSubmodelDescriptor.Builder().id(id).idShort("Remote")
                .endpoints(List.of(new DefaultEndpoint.Builder()._interface("SUBMODEL-3.0")
                        .protocolInformation(new DefaultProtocolInformation.Builder().href(href)
                                .endpointProtocol("HTTP").build())
                        .build()))
                .build();
    }

    /** The JSON of an AAS model object or descriptor, written with the SDK's AAS4J mapper. */
    public static String json(Object value) {
        try {
            return AasJson.mapper().writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A page envelope without cursor. */
    public static String page(Object... results) {
        var entries = new StringBuilder();
        for (var result : results) {
            entries.append(entries.isEmpty() ? "" : ",").append(json(result));
        }
        return "{\"paging_metadata\":{},\"result\":[" + entries + "]}";
    }
}
