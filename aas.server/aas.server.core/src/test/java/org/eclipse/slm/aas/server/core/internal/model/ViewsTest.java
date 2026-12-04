package org.eclipse.slm.aas.server.core.internal.model;

import org.eclipse.digitaltwin.aas4j.v3.model.Blob;
import org.eclipse.digitaltwin.aas4j.v3.model.Entity;
import org.eclipse.digitaltwin.aas4j.v3.model.Operation;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.Range;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementCollection;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementList;
import org.eclipse.slm.aas.core.modifier.Modifiers.Extent;
import org.eclipse.slm.aas.core.modifier.Modifiers.Level;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.testing.TestSubmodels;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ViewsTest {

    private final org.eclipse.digitaltwin.aas4j.v3.model.Submodel submodel = TestSubmodels.nameplate();

    private SubmodelElement element(org.eclipse.digitaltwin.aas4j.v3.model.Submodel s, String path) {
        return IdShortPath.parse(path).find(s).orElseThrow();
    }

    @Test
    void deepKeepsEverythingAndNeverModifiesTheOriginal() {
        var copy = Views.withModifiers(submodel, null, Extent.WITH_BLOB_VALUE);

        assertThat(copy).isEqualTo(submodel).isNotSameAs(submodel);
    }

    @Test
    void coreOnASubmodelDropsTheChildrenOfTopLevelElements() {
        var core = Views.withModifiers(submodel, Level.CORE, Extent.WITH_BLOB_VALUE);

        assertThat(core.getSubmodelElements()).hasSize(submodel.getSubmodelElements().size());
        assertThat(((SubmodelElementCollection) element(core, "Nameplate")).getValue()).isEmpty();
        assertThat(((SubmodelElementList) element(core, "Readings")).getValue()).isEmpty();
        assertThat(((Entity) element(core, "Device")).getStatements()).isEmpty();
        assertThat(((SubmodelElementCollection) element(submodel, "Nameplate")).getValue()).hasSize(2);
    }

    @Test
    void coreOnAnElementKeepsItsDirectChildrenOnly() {
        var core = (SubmodelElementCollection) Views.withModifiers(element(submodel, "Nameplate"), Level.CORE, null);

        assertThat(core.getValue()).extracting(SubmodelElement::getIdShort).containsExactly("Serial", "Address");
        assertThat(((SubmodelElementCollection) core.getValue().get(1)).getValue()).isEmpty();
    }

    @Test
    void withoutBlobValueIsTheDefaultAndReachesOperationVariables() {
        var withoutBlob = Views.withModifiers(submodel, null, null);
        var withBlob = Views.withModifiers(submodel, null, Extent.WITH_BLOB_VALUE);

        assertThat(((Blob) element(withoutBlob, "Image")).getValue()).isNull();
        assertThat(((Blob) element(withoutBlob, "Image")).getContentType()).isEqualTo("image/png");
        assertThat(((Blob) element(withBlob, "Image")).getValue()).isNotNull();
    }

    @Test
    void metadataLeavesOutTheValueAttributes() {
        assertThat(Views.metadata(submodel).getSubmodelElements()).isEmpty();
        assertThat(Views.metadata(submodel).getSemanticId()).isEqualTo(submodel.getSemanticId());

        var property = (Property) Views.metadata(element(submodel, "Temperature"));
        assertThat(property.getValue()).isNull();
        assertThat(property.getValueType()).isEqualTo(((Property) element(submodel, "Temperature")).getValueType());
        var range = (Range) Views.metadata(element(submodel, "Limits"));
        assertThat(range.getMin()).isNull();
        assertThat(range.getMax()).isNull();
        var entity = (Entity) Views.metadata(element(submodel, "Device"));
        assertThat(entity.getStatements()).isEmpty();
        assertThat(entity.getEntityType()).isNull();
        assertThat(entity.getGlobalAssetId()).isNull();
        var blob = (Blob) Views.metadata(element(submodel, "Image"));
        assertThat(blob.getValue()).isNull();
        assertThat(blob.getContentType()).isNull();
        assertThat(((Operation) Views.metadata(element(submodel, "Reset"))).getInputVariables()).isEmpty();
        assertThat(((SubmodelElementList) Views.metadata(element(submodel, "Readings"))).getValue()).isEmpty();
    }
}
