package org.eclipse.slm.aas.server.core.internal.json;

import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodel;
import org.eclipse.slm.aas.core.valueonly.ValueOnly;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class AasServerJsonTest {

    private final AasServerJson json = AasServerJson.shared();
    private final SubmodelElement property = new DefaultProperty.Builder().idShort("P").valueType(DataTypeDefXsd.INT)
            .value("1").build();

    private static String text(byte[] bytes) {
        return new String(bytes, StandardCharsets.UTF_8);
    }

    @Test
    void listsAndPagesKeepModelType() {
        assertThat(text(json.writeList(List.of(property), SubmodelElement.class)))
                .isEqualTo("[{\"modelType\":\"Property\",\"value\":\"1\",\"valueType\":\"xs:int\",\"idShort\":\"P\"}]");
        assertThat(text(json.writePage(List.of(property), Optional.of("c1"), SubmodelElement.class)))
                .startsWith("{\"paging_metadata\":{\"cursor\":\"c1\"},\"result\":[{\"modelType\":\"Property\"");
        assertThat(text(json.writePage(List.of("A", "B"), Optional.empty(), String.class)))
                .isEqualTo("{\"paging_metadata\":{},\"result\":[\"A\",\"B\"]}");
    }

    @Test
    void valuePagesWrapTheValueOnlyResult() {
        var value = ValueOnly.parse("{\"P\":1}");

        assertThat(text(json.writeValuePage(value, Optional.empty())))
                .isEqualTo("{\"paging_metadata\":{},\"result\":{\"P\":1}}");
        assertThat(text(json.writeValue(value))).isEqualTo("{\"P\":1}");
    }

    @Test
    void copyIsDeep() {
        Submodel submodel = new DefaultSubmodel.Builder().id("urn:x").submodelElements(property).build();

        var copy = json.copy(submodel, Submodel.class);
        copy.getSubmodelElements().clear();

        assertThat(copy).isNotSameAs(submodel);
        assertThat(submodel.getSubmodelElements()).hasSize(1);
    }
}
