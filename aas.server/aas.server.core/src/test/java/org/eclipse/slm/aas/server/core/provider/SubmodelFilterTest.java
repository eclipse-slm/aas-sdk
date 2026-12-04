package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.slm.aas.server.core.testing.TestSubmodels;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SubmodelFilterTest {

    private final org.eclipse.digitaltwin.aas4j.v3.model.Submodel submodel =
            TestSubmodels.plain("urn:x", "Nameplate", "urn:sem:np");

    @Test
    void matchesSemanticIdKeyValueAndIdShort() {
        assertThat(SubmodelFilter.none().matches(submodel, true, true)).isTrue();
        assertThat(new SubmodelFilter("urn:sem:np", "Nameplate").matches(submodel, true, true)).isTrue();
        assertThat(new SubmodelFilter("urn:sem:other", null).matches(submodel, true, true)).isFalse();
        assertThat(new SubmodelFilter(null, "Other").matches(submodel, true, true)).isFalse();
        assertThat(new SubmodelFilter("urn:sem:np", null).matches(TestSubmodels.plain("urn:y", "Y", null), true, true))
                .isFalse();
    }

    @Test
    void appliesOnlyTheSelectedFilters() {
        var filter = new SubmodelFilter("urn:sem:other", "Other");

        assertThat(filter.matches(submodel, false, false)).isTrue();
        assertThat(filter.matches(submodel, true, false)).isFalse();
        assertThat(filter.matches(submodel, false, true)).isFalse();
    }
}
