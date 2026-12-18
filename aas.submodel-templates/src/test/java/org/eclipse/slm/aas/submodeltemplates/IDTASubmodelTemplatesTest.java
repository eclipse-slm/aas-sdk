package org.eclipse.slm.aas.submodeltemplates;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class IDTASubmodelTemplatesTest {

    @Test
    void keepsTheSemanticIdsOfTheRemovedClientsModule() {
        assertThat(IDTASubmodelTemplates.NAMEPLATE_V2_SUBMODEL_SEMANTIC_ID)
                .isEqualTo("https://admin-shell.io/zvei/nameplate/2/0/Nameplate");
        assertThat(IDTASubmodelTemplates.NAMEPLATE_V3_SUBMODEL_SEMANTIC_ID)
                .isEqualTo("https://admin-shell.io/idta/nameplate/3/0/Nameplate");
        assertThat(IDTASubmodelTemplates.SOFTWARE_NAMEPLATE_SUBMODEL_SEMANTIC_ID)
                .isEqualTo("https://admin-shell.io/idta/SoftwareNameplate/1/0");
    }
}
