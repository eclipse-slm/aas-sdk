package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.slm.aas.server.core.testing.TestShells;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ConceptDescriptionFilterTest {

    private final org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription temperature =
            TestShells.conceptDescription("urn:cd:temp", "Temperature", "0173-1#02-AAA123#001");
    private final org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription plain =
            TestShells.conceptDescription("urn:cd:plain", "Plain", null);

    @Test
    void matchesIdShortIsCaseOfAndDataSpecificationByTypeAndKeys() {
        var isCaseOf = TestShells.globalReference("0173-1#02-AAA123#001");
        var iec = TestShells.globalReference(TestShells.IEC61360);

        assertThat(ConceptDescriptionFilter.none().matches(plain)).isTrue();
        assertThat(ConceptDescriptionFilter.builder().idShort("Temperature").isCaseOf(isCaseOf)
                .dataSpecificationRef(iec).build().matches(temperature)).isTrue();
        assertThat(ConceptDescriptionFilter.none().withIsCaseOf(isCaseOf).matches(plain)).isFalse();
        assertThat(ConceptDescriptionFilter.none().withDataSpecificationRef(iec).matches(plain)).isFalse();
        assertThat(ConceptDescriptionFilter.none().withIsCaseOf(TestShells.globalReference("other"))
                .matches(temperature)).isFalse();
        var modelReference = TestShells.submodelReference("0173-1#02-AAA123#001");
        assertThat(ConceptDescriptionFilter.none().withIsCaseOf(modelReference).matches(temperature)).isFalse();
    }

    @Test
    void buildsAndCopiesWithValueSemantics() {
        var filter = ConceptDescriptionFilter.builder().idShort("T")
                .isCaseOf(TestShells.globalReference("x")).build();

        assertThat(filter).isEqualTo(ConceptDescriptionFilter.none().withIdShort("T")
                        .withIsCaseOf(TestShells.globalReference("x")))
                .hasSameHashCodeAs(ConceptDescriptionFilter.none().withIdShort("T")
                        .withIsCaseOf(TestShells.globalReference("x")));
        assertThat(filter.toString()).contains("isCaseOf=[x]");
        assertThat(ConceptDescriptionFilter.builder().build().isEmpty()).isTrue();
        assertThat(filter.isEmpty()).isFalse();
    }
}
