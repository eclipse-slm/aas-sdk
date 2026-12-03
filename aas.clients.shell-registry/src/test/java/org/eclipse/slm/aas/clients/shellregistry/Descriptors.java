package org.eclipse.slm.aas.clients.shellregistry;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShellDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetKind;
import org.eclipse.digitaltwin.aas4j.v3.model.Endpoint;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetAdministrationShellDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultEndpoint;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProtocolInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodelDescriptor;

final class Descriptors {

    private Descriptors() {
    }

    static AssetAdministrationShellDescriptor shell(String id, String idShort) {
        return shell(id, idShort, AssetKind.INSTANCE, null);
    }

    static AssetAdministrationShellDescriptor shell(String id, String idShort, AssetKind assetKind, String assetType) {
        return new DefaultAssetAdministrationShellDescriptor.Builder()
                .id(id)
                .idShort(idShort)
                .assetKind(assetKind)
                .assetType(assetType)
                .globalAssetId("urn:asset:" + idShort)
                .endpoints(endpoint("AAS-3.0", "http://localhost/shells/" + idShort))
                .build();
    }

    static SubmodelDescriptor submodel(String id, String idShort) {
        return new DefaultSubmodelDescriptor.Builder()
                .id(id)
                .idShort(idShort)
                .endpoints(endpoint("SUBMODEL-3.0", "http://localhost/submodels/" + idShort))
                .build();
    }

    static String shellJson(String id, String idShort) {
        return """
                {"id":"%s","idShort":"%s","assetKind":"Instance","endpoints":[{"interface":"AAS-3.0",
                "protocolInformation":{"href":"http://localhost/shells/%s"}}]}""".formatted(id, idShort, idShort);
    }

    static String submodelJson(String id, String idShort) {
        return """
                {"id":"%s","idShort":"%s","endpoints":[{"interface":"SUBMODEL-3.0",
                "protocolInformation":{"href":"http://localhost/submodels/%s"}}]}""".formatted(id, idShort, idShort);
    }

    private static Endpoint endpoint(String interfaceName, String href) {
        return new DefaultEndpoint.Builder()
                ._interface(interfaceName)
                .protocolInformation(new DefaultProtocolInformation.Builder()
                        .endpointProtocol("http")
                        .href(href)
                        .build())
                .build();
    }
}
