package org.eclipse.slm.aas.model;

import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.QualifierKind;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SubmodelUtilsTest {

    @Test
    void generatesAnExternalSemanticIdWithOneGlobalReferenceKey() {
        var semanticId = SubmodelUtils.generateSemanticId("https://admin-shell.io/idta/SoftwareNameplate/1/0");

        assertThat(semanticId.getType()).isEqualTo(ReferenceTypes.EXTERNAL_REFERENCE);
        assertThat(semanticId.getKeys()).singleElement().satisfies(key -> {
            assertThat(key.getType()).isEqualTo(KeyTypes.GLOBAL_REFERENCE);
            assertThat(key.getValue()).isEqualTo("https://admin-shell.io/idta/SoftwareNameplate/1/0");
        });
    }

    @Test
    void generatesLangStringsAndAMutableEnglishDescription() {
        var langString = SubmodelUtils.generateLangString("de", "Typenschild");
        assertThat(langString.getLanguage()).isEqualTo("de");
        assertThat(langString.getText()).isEqualTo("Typenschild");

        var description = SubmodelUtils.generateEnglishDescription("Nameplate");
        assertThat(description).singleElement().satisfies(text -> {
            assertThat(text.getLanguage()).isEqualTo("en");
            assertThat(text.getText()).isEqualTo("Nameplate");
        });
        description.add(SubmodelUtils.generateLangString("de", "Typenschild"));
        assertThat(description).hasSize(2);
    }

    @Test
    void keepsTheMultiplicityQualifiersAndCategories() {
        assertThat(SubmodelUtils.QUALIFIER_ZERO_TO_ONE.getKind()).isEqualTo(QualifierKind.CONCEPT_QUALIFIER);
        assertThat(SubmodelUtils.QUALIFIER_ZERO_TO_ONE.getType()).isEqualTo("Multiplicity");
        assertThat(SubmodelUtils.QUALIFIER_ZERO_TO_ONE.getValueType()).isEqualTo(DataTypeDefXsd.STRING);
        assertThat(SubmodelUtils.QUALIFIER_ZERO_TO_ONE.getValue()).isEqualTo("ZeroToOne");
        assertThat(SubmodelUtils.QUALIFIER_ONE.getValue()).isEqualTo("One");
        assertThat(SubmodelUtils.CATEGORY_CONSTANT).isEqualTo("CONSTANT");
        assertThat(SubmodelUtils.CATEGORY_PARAMETER).isEqualTo("PARAMETER");
    }
}
