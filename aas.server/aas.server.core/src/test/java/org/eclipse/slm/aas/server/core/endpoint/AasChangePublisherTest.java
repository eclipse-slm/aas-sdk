package org.eclipse.slm.aas.server.core.endpoint;

import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodel;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.AasChangeEvent.Type;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.testing.MemoryProviders;
import org.eclipse.slm.aas.server.core.testing.TestSubmodels;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AasChangePublisherTest {

    private final List<String> calls = new CopyOnWriteArrayList<>();
    private final AasEndpoint endpoint = AasEndpoint.builder("/api").apiVersion(ApiVersion.V3_0)
            .submodels(new MemoryProviders.Submodels("urn:test:sm:", TestSubmodels.nameplate()))
            .changeListeners(e -> calls.add("endpoint " + e.type()))
            .build();

    private AasChangeEvent updated() {
        var submodel = new DefaultSubmodel.Builder().id("urn:test:sm:aid").idShort("aid").build();
        return AasChangeEvent.builder(Type.SUBMODEL_UPDATED, endpoint, RequestContext.of(ApiVersion.V3_0))
                .submodelId("urn:test:sm:aid").submodel(submodel).build();
    }

    @Test
    void callsTheEndpointListenersFirstThenTheAdditionalOnes() {
        var publisher = new AasChangePublisher(List.of(e -> calls.add("additional " + e.submodel().orElseThrow().getIdShort())));

        publisher.publish(updated());

        assertThat(calls).containsExactly("endpoint SUBMODEL_UPDATED", "additional aid");
    }

    @Test
    void aFailingListenerDoesNotStopTheOthers() {
        var publisher = new AasChangePublisher(List.of(
                e -> {
                    throw new IllegalStateException("boom");
                },
                e -> calls.add("second")));

        publisher.publish(updated());

        assertThat(calls).containsExactly("endpoint SUBMODEL_UPDATED", "second");
    }

    @Test
    void theSubmodelMustBelongToASubmodelEventWithItsId() {
        var other = new DefaultSubmodel.Builder().id("urn:test:sm:other").build();
        var ctx = RequestContext.of(ApiVersion.V3_0);

        assertThatThrownBy(() -> AasChangeEvent.builder(Type.SUBMODEL_CREATED, endpoint, ctx)
                .submodelId("urn:test:sm:aid").submodel(other).build()).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> AasChangeEvent.builder(Type.SHELL_CREATED, endpoint, ctx)
                .shellId("urn:test:aas:1").submodel(other).build()).isInstanceOf(IllegalStateException.class);
        assertThat(AasChangeEvent.builder(Type.SUBMODEL_DELETED, endpoint, ctx).submodelId("urn:test:sm:aid").build()
                .submodel()).isEmpty();
    }
}
