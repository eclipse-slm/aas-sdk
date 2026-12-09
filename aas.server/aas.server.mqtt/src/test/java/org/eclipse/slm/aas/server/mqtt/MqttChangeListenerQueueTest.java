package org.eclipse.slm.aas.server.mqtt;

import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.AasChangeEvent;
import org.eclipse.slm.aas.server.core.endpoint.AasChangeEvent.Type;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.SubmodelProvider;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The parts of {@link MqttChangeListener} that need no broker. */
class MqttChangeListenerQueueTest {

    private final AasEndpoint endpoint = AasEndpoint.builder("/api").apiVersion(ApiVersion.V3_0)
            .submodels(new SubmodelProvider() {
                @Override
                public boolean handles(String submodelId) {
                    return true;
                }

                @Override
                public Optional<org.eclipse.digitaltwin.aas4j.v3.model.Submodel> getSubmodel(String id, RequestContext ctx) {
                    return Optional.empty();
                }
            })
            .build();

    private AasChangeEvent event(Type type, String id) {
        var builder = AasChangeEvent.builder(type, endpoint, RequestContext.of(ApiVersion.V3_0));
        return type.isShellChange() ? builder.shellId(id).build() : builder.submodelId(id).build();
    }

    @Test
    void dropsEventsWhenTheQueueIsFullAndIgnoresShellEvents() {
        try (var listener = new MqttChangeListener(new MqttEventsSettings("tcp://localhost:1", "c", null, null, "r", 1, 1))) {
            listener.onChange(event(Type.SHELL_CREATED, "urn:test:aas:1"));
            listener.onChange(event(Type.SUBMODEL_CREATED, "urn:test:sm:a"));
            listener.onChange(event(Type.SUBMODEL_CREATED, "urn:test:sm:b"));

            assertThat(listener.pendingEvents()).isEqualTo(1);
            assertThat(listener.droppedEvents()).isEqualTo(1);
        }
    }

    @Test
    void rejectsInvalidSettingsAndHidesThePassword() {
        assertThatThrownBy(() -> new MqttEventsSettings("tcp://h:1", "c", null, null, "a/b", 1, 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MqttEventsSettings("tcp://h:1", "c", null, null, "r", 3, 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MqttEventsSettings("tcp://h:1", "c", null, null, "r", 1, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(new MqttEventsSettings("tcp://h:1", "c", "u", "secret", "r", 1, 1).toString()).doesNotContain("secret");
    }
}
