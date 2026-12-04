package org.eclipse.slm.aas.clients.core.operation;

import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationRequest;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationResult;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationRequest;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationVariable;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProperty;
import org.eclipse.slm.aas.clients.core.async.ExecutionState;
import org.eclipse.slm.aas.clients.core.http.AasJson;
import org.eclipse.slm.aas.clients.core.valueonly.ValueNode;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnly;
import org.junit.jupiter.api.Test;

import javax.xml.datatype.DatatypeFactory;
import java.math.BigDecimal;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** JSON form of the operation request and result DTOs (aas4j types and the ValueOnly records). */
class OperationDtoJsonTest {

    @Test
    void aas4jOperationRequestIsWrittenInSpecForm() throws Exception {
        var request = new DefaultOperationRequest.Builder()
                .inputArguments(new DefaultOperationVariable.Builder()
                        .value(new DefaultProperty.Builder().idShort("a").valueType(DataTypeDefXsd.INT).value("5").build())
                        .build())
                .clientTimeoutDuration(DatatypeFactory.newInstance().newDuration("PT10S"))
                .build();

        var json = AasJson.mapper().readTree(AasJson.mapper().writeValueAsString(request));

        assertThat(json.get("clientTimeoutDuration").asText()).isEqualTo("PT10S");
        assertThat(json.at("/inputArguments/0/value/modelType").asText()).isEqualTo("Property");
        assertThat(json.at("/inputArguments/0/value/idShort").asText()).isEqualTo("a");
        assertThat(AasJson.mapper().writeValueAsString(new DefaultOperationRequest.Builder().build())).isEqualTo("{}");
        assertThat(AasJson.mapper().readValue("{\"clientTimeoutDuration\":\"PT1M\"}", OperationRequest.class)
                .getClientTimeoutDuration().toString()).isEqualTo("PT1M");
    }

    @Test
    void aas4jOperationResultIsReadIncludingBasyxForm() throws Exception {
        var full = AasJson.mapper().readValue("""
                {"executionState":"Completed","success":true,"messages":[{"messageType":"Info","text":"done"}],
                 "outputArguments":[{"value":{"modelType":"Property","idShort":"sum","valueType":"xs:int","value":"42"}}],
                 "inoutputArguments":[]}""", OperationResult.class);
        // BaSyx milestone-15 sends neither executionState nor messages
        var basyx = AasJson.mapper().readValue("""
                {"success":true,"inoutputArguments":[],"outputArguments":[{"value":{"modelType":"Property",
                "value":"42","valueType":"xs:int","idShort":"sum"}}]}""", OperationResult.class);

        assertThat(full.getExecutionState()).isEqualTo(org.eclipse.digitaltwin.aas4j.v3.model.ExecutionState.COMPLETED);
        assertThat(full.getSuccess()).isTrue();
        assertThat(full.getMessages()).singleElement().satisfies(m -> assertThat(m.getText()).isEqualTo("done"));
        assertThat(((Property) full.getOutputArguments().get(0).getValue()).getValue()).isEqualTo("42");
        assertThat(basyx.getExecutionState()).isNull();
        assertThat(basyx.getSuccess()).isTrue();
        assertThat(basyx.getOutputArguments()).hasSize(1);
    }

    @Test
    void valueOnlyRequestIsWrittenExactly() throws Exception {
        var request = new OperationRequestValueOnly(ValueOnly.parse("{\"a\":5,\"d\":100000.00}"),
                ValueOnly.parse("{\"io\":\"x\"}"), Duration.ofSeconds(90));

        assertThat(AasJson.mapper().writeValueAsString(request)).isEqualTo(
                "{\"inputArguments\":{\"a\":5,\"d\":100000.00},\"inoutputArguments\":{\"io\":\"x\"},"
                        + "\"clientTimeoutDuration\":\"PT1M30S\"}");
        assertThat(AasJson.mapper().writeValueAsString(OperationRequestValueOnly.of(ValueOnly.parse("{}"), null)))
                .isEqualTo("{\"inputArguments\":{}}");
    }

    @Test
    void valueOnlyRequestRejectsNonPositiveTimeout() {
        assertThatThrownBy(() -> OperationRequestValueOnly.of(null, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> OperationRequestValueOnly.of(null, Duration.ofSeconds(-1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void valueOnlyResultIsReadExactly() throws Exception {
        var result = AasJson.mapper().readValue("""
                {"executionState":"Completed","success":true,"messages":[{"text":"ok"}],
                 "outputArguments":{"sum":126789675432332938792837429837429837429},"inoutputArguments":{"io":"changed"}}""",
                OperationResultValueOnly.class);

        assertThat(result.executionState()).isEqualTo(ExecutionState.COMPLETED);
        assertThat(result.isSuccess()).isTrue();
        assertThat(result.messages()).extracting("text").containsExactly("ok");
        assertThat(result.outputArguments().get("sum").asDecimal())
                .isEqualTo(new BigDecimal("126789675432332938792837429837429837429"));
        assertThat(result.inoutput()).map(v -> v.get("io")).contains(ValueNode.text("changed"));
    }

    @Test
    void valueOnlyResultToleratesMissingAndUnknownFields() throws Exception {
        var result = AasJson.mapper().readValue("{\"executionState\":\"Paused\",\"extra\":1}",
                OperationResultValueOnly.class);

        assertThat(result.executionState()).isEqualTo(ExecutionState.UNKNOWN);
        assertThat(result.success()).isNull();
        assertThat(result.isSuccess()).isFalse();
        assertThat(result.messages()).isEmpty();
        assertThat(result.output()).isEmpty();
        assertThat(result.inoutput()).isEmpty();
    }
}
