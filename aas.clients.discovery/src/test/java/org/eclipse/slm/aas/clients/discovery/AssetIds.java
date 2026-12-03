package org.eclipse.slm.aas.clients.discovery;

import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.SpecificAssetId;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultKey;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSpecificAssetId;

final class AssetIds {

    private AssetIds() {
    }

    static SpecificAssetId assetId(String name, String value) {
        return new DefaultSpecificAssetId.Builder().name(name).value(value).build();
    }

    static SpecificAssetId serial(String value) {
        return assetId("serial", value);
    }

    static SpecificAssetId globalAssetId(String value) {
        return assetId("globalAssetId", value);
    }

    static SpecificAssetId withExternalSubject(String name, String value, String subject) {
        return new DefaultSpecificAssetId.Builder()
                .name(name)
                .value(value)
                .externalSubjectId(new DefaultReference.Builder()
                        .type(ReferenceTypes.EXTERNAL_REFERENCE)
                        .keys(new DefaultKey.Builder().type(KeyTypes.GLOBAL_REFERENCE).value(subject).build())
                        .build())
                .build();
    }
}
