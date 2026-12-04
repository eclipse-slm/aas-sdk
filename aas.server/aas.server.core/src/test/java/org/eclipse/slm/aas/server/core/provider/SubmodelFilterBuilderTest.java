package org.eclipse.slm.aas.server.core.provider;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SubmodelFilterBuilderTest {

    @Test
    void buildsAndCopiesWithValueSemantics() {
        var filter = SubmodelFilter.builder().semanticId("urn:sem").idShort("Nameplate").build();

        assertThat(filter.semanticId()).isEqualTo("urn:sem");
        assertThat(filter.idShort()).isEqualTo("Nameplate");
        assertThat(filter).isEqualTo(SubmodelFilter.none().withSemanticId("urn:sem").withIdShort("Nameplate"))
                .hasSameHashCodeAs(SubmodelFilter.none().withSemanticId("urn:sem").withIdShort("Nameplate"));
        assertThat(filter.toString()).contains("urn:sem").contains("Nameplate");
        assertThat(SubmodelFilter.builder().build()).isEqualTo(SubmodelFilter.none());
        assertThat(SubmodelFilter.none().isEmpty()).isTrue();
        assertThat(filter.isEmpty()).isFalse();
    }
}
