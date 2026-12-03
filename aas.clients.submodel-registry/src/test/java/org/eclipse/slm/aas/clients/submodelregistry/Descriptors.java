package org.eclipse.slm.aas.clients.submodelregistry;

import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultEndpoint;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProtocolInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodelDescriptor;

final class Descriptors {

    private Descriptors() {
    }

    static SubmodelDescriptor descriptor(String id, String idShort) {
        return new DefaultSubmodelDescriptor.Builder()
                .id(id)
                .idShort(idShort)
                .endpoints(new DefaultEndpoint.Builder()
                        ._interface("SUBMODEL-3.0")
                        .protocolInformation(new DefaultProtocolInformation.Builder()
                                .endpointProtocol("http")
                                .href("http://localhost/submodels/" + idShort)
                                .build())
                        .build())
                .build();
    }

    static String json(String id, String idShort) {
        return """
                {"id":"%s","idShort":"%s","endpoints":[{"interface":"SUBMODEL-3.0",
                "protocolInformation":{"href":"http://localhost/submodels/%s"}}]}""".formatted(id, idShort, idShort);
    }
}
