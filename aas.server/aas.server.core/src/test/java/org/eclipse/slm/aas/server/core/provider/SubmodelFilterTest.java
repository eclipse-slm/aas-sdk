package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.slm.aas.server.core.testing.TestSubmodels;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SubmodelFilterTest {

    private final org.eclipse.digitaltwin.aas4j.v3.model.Submodel submodel =
            TestSubmodels.plain("urn:x", "Nameplate", "urn:sem:np");

    @Test
    void matchesSemanticIdKeyValueAndIdShort() {
        assertThat(SubmodelFilter.none().matches(submodel)).isTrue();
        assertThat(SubmodelFilter.builder().semanticId("urn:sem:np").idShort("Nameplate").build().matches(submodel)).isTrue();
        assertThat(SubmodelFilter.builder().semanticId("urn:sem:other").idShort(null).build().matches(submodel)).isFalse();
        assertThat(SubmodelFilter.builder().semanticId(null).idShort("Other").build().matches(submodel)).isFalse();
        assertThat(SubmodelFilter.builder().semanticId("urn:sem:np").idShort(null).build().matches(TestSubmodels.plain("urn:y", "Y", null)))
                .isFalse();
    }
}
