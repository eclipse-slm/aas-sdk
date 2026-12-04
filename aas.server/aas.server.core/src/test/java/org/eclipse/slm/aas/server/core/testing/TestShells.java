package org.eclipse.slm.aas.server.core.testing;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetKind;
import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultConceptDescription;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultDataSpecificationIec61360;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultEmbeddedDataSpecification;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultKey;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultLangStringPreferredNameTypeIec61360;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultResource;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSpecificAssetId;

import java.util.Arrays;

/** Shells and concept descriptions for the core tests. */
public final class TestShells {

    /** The data specification of IEC 61360 content. */
    public static final String IEC61360 = "https://admin-shell.io/DataSpecificationTemplates/DataSpecificationIec61360/3";

    private TestShells() {
    }

    /**
     * A shell with a global asset id, the specific asset id {@code serial=<idShort>-sn} and model references to the
     * given submodels.
     */
    public static AssetAdministrationShell shell(String id, String idShort, String... submodelIds) {
        return new DefaultAssetAdministrationShell.Builder()
                .id(id)
                .idShort(idShort)
                .assetInformation(new DefaultAssetInformation.Builder()
                        .assetKind(AssetKind.INSTANCE)
                        .globalAssetId("urn:asset:" + idShort)
                        .specificAssetIds(new DefaultSpecificAssetId.Builder().name("serial").value(idShort + "-sn")
                                .build())
                        .build())
                .submodels(Arrays.stream(submodelIds).map(TestShells::submodelReference).toList())
                .build();
    }

    /** {@link #shell} with a default thumbnail. */
    public static AssetAdministrationShell shellWithThumbnail(String id, String idShort) {
        var shell = shell(id, idShort);
        shell.getAssetInformation().setDefaultThumbnail(new DefaultResource.Builder().path("thumbnail.png")
                .contentType("image/png").build());
        return shell;
    }

    /** A model reference to a submodel. */
    public static Reference submodelReference(String submodelId) {
        return new DefaultReference.Builder().type(ReferenceTypes.MODEL_REFERENCE)
                .keys(new DefaultKey.Builder().type(KeyTypes.SUBMODEL).value(submodelId).build()).build();
    }

    /** An external reference with one global key. */
    public static Reference globalReference(String value) {
        return new DefaultReference.Builder().type(ReferenceTypes.EXTERNAL_REFERENCE)
                .keys(new DefaultKey.Builder().type(KeyTypes.GLOBAL_REFERENCE).value(value).build()).build();
    }

    /**
     * A concept description; with {@code isCaseOf} (an external reference) and IEC 61360 content if
     * {@code isCaseOf} is not {@code null}.
     */
    public static ConceptDescription conceptDescription(String id, String idShort, String isCaseOf) {
        var builder = new DefaultConceptDescription.Builder().id(id).idShort(idShort);
        if (isCaseOf != null) {
            builder.isCaseOf(globalReference(isCaseOf))
                    .embeddedDataSpecifications(new DefaultEmbeddedDataSpecification.Builder()
                            .dataSpecification(globalReference(IEC61360))
                            .dataSpecificationContent(new DefaultDataSpecificationIec61360.Builder()
                                    .preferredName(new DefaultLangStringPreferredNameTypeIec61360.Builder()
                                            .language("en").text(idShort).build())
                                    .build())
                            .build());
        }
        return builder.build();
    }
}
