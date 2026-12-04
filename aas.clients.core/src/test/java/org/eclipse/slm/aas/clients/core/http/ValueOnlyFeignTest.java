package org.eclipse.slm.aas.clients.core.http;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import feign.Param;
import feign.RequestLine;
import org.eclipse.slm.aas.clients.core.error.BadRequestException;
import org.eclipse.slm.aas.clients.core.valueonly.ValueNode;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnly;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.math.BigDecimal;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** {@link AasDecoder} and {@link AasJsonEncoder} handle {@link ValueOnly} bodies (used by phase 4 clients). */
class ValueOnlyFeignTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    interface ValueApi {
        @RequestLine("GET /submodel/$value")
        ValueOnly getSubmodelValue();

        @RequestLine("GET /submodel/submodel-elements/{path}/$value")
        ValueOnly getElementValue(@Param("path") String idShortPath);

        @RequestLine("POST /submodel/submodel-elements/{path}/invoke/$value")
        ValueOnly invokeValueOnly(@Param("path") String idShortPath, ValueOnly request);

        @RequestLine("PATCH /submodel/submodel-elements/{path}/$value")
        void patchElementValue(@Param("path") String idShortPath, ValueOnly value);
    }

    private ValueApi api() {
        return AasFeignClientFactory.create(ValueApi.class,
                new AasClientConfig(wm.baseUrl(), null, false, null, null, null, null));
    }

    @Test
    void decodesSubmodelValuesExactly() {
        wm.stubFor(get("/submodel/$value").willReturn(okJson("""
                {"PDecimal":100000.00,"PInteger":126789675432332938792837429837429837429,"Coll":{"Inner":"2.5"}}""")));

        var value = api().getSubmodelValue();

        assertThat(value.get("PDecimal").asDecimal()).isEqualTo(new BigDecimal("100000.00"));
        assertThat(value.get("PInteger").asText()).isEqualTo("126789675432332938792837429837429837429");
        assertThat(value.get("Coll.Inner").asDouble()).isEqualTo(2.5);
        wm.verify(getRequestedFor(urlEqualTo("/submodel/$value")).withHeader("Accept", equalTo("application/json")));
    }

    @Test
    void decodesBareElementValues() {
        wm.stubFor(get("/submodel/submodel-elements/MaxRotationSpeed/$value").willReturn(okJson("5000")));
        wm.stubFor(get("/submodel/submodel-elements/Empty/$value").willReturn(okJson("null")));

        assertThat(api().getElementValue("MaxRotationSpeed").root()).isEqualTo(ValueNode.number(5000));
        assertThat(api().getElementValue("Empty").root().isNull()).isTrue();
    }

    @Test
    void decodesAnEmptyBodyAsNull() {
        wm.stubFor(get("/submodel/$value").willReturn(aResponse().withStatus(200)));

        assertThat(api().getSubmodelValue()).isNull();
    }

    @Test
    void decodesNoContentAsNull() {
        wm.stubFor(get("/submodel/$value").willReturn(aResponse().withStatus(204)));

        assertThat(api().getSubmodelValue()).isNull();
    }

    @Test
    void encodesValueOnlyBodiesExactly() {
        // request and result of the IDTA-01001 V3.2 example "Value-Only for Invoking of Operations"
        wm.stubFor(post(urlEqualTo("/submodel/submodel-elements/add/invoke/$value"))
                .willReturn(okJson("{\"outputArguments\":{\"out1\":5002}}")));

        var result = api().invokeValueOnly("add",
                ValueOnly.parse("{\"inputArguments\":{\"arg1\":5000,\"arg2\":2.50}}"));

        assertThat(result.get("outputArguments.out1").asInt()).isEqualTo(5002);
        wm.verify(postRequestedFor(urlEqualTo("/submodel/submodel-elements/add/invoke/$value"))
                .withHeader("Content-Type", containing("application/json"))
                .withRequestBody(equalTo("{\"inputArguments\":{\"arg1\":5000,\"arg2\":2.50}}")));
    }

    @Test
    void patchesValueOnlyBodiesExactly() {
        wm.stubFor(patch(urlEqualTo("/submodel/submodel-elements/MaxRotationSpeed/$value")).willReturn(noContent()));

        api().patchElementValue("MaxRotationSpeed", ValueOnly.parse("5000.50"));

        wm.verify(patchRequestedFor(urlEqualTo("/submodel/submodel-elements/MaxRotationSpeed/$value"))
                .withHeader("Content-Type", containing("application/json"))
                .withRequestBody(equalTo("5000.50")));
    }

    @Test
    void errorsStillGoThroughTheErrorDecoder() {
        wm.stubFor(get("/submodel/$value").willReturn(aResponse().withStatus(400)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"messages\":[{\"code\":\"400\",\"messageType\":\"Error\",\"text\":\"no value\"}]}")));

        assertThatThrownBy(() -> api().getSubmodelValue()).isInstanceOf(BadRequestException.class)
                .hasMessageContaining("no value");
    }

    @Test
    void invalidJsonFailsWithTheParserMessage() {
        wm.stubFor(get("/submodel/$value").willReturn(okJson("{\"a\":1,\"a\":2}")));

        assertThatThrownBy(() -> api().getSubmodelValue())
                .hasRootCauseInstanceOf(IllegalArgumentException.class)
                .rootCause().hasMessageContaining("duplicate key 'a'");
    }
}
