package org.eclipse.slm.aas.clients.events;

import org.eclipse.slm.aas.core.events.SubmodelRepositoryTopics.Type;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The parts of the subscriber that need no broker. */
class SubmodelEventTest {

    @Test
    void parsesSubmodelPayloadsAndRejectsOthers() {
        var submodel = SubmodelEventSubscriber.parse("""
                {"modelType":"Submodel","id":"sm-1","semanticId":{"type":"ExternalReference","keys":[
                  {"type":"GlobalReference","value":"urn:sem"}]}}
                """.getBytes(StandardCharsets.UTF_8));

        assertThat(submodel).hasValueSatisfying(s -> assertThat(s.getId()).isEqualTo("sm-1"));
        assertThat(new SubmodelEvent(Type.UPDATED, "r", "sm-1", submodel).semanticId()).contains("urn:sem");
        assertThat(new SubmodelEvent(Type.UPDATED, "r", "sm-1", Optional.empty()).semanticId()).isEmpty();
        assertThat(SubmodelEventSubscriber.parse("nope".getBytes(StandardCharsets.UTF_8))).isEmpty();
    }

    @Test
    void settingsHideThePassword() {
        assertThat(new SubmodelEventSubscriber.Settings("tcp://h:1", "c", "u", "secret", 1).toString()).doesNotContain("secret");
        assertThatThrownBy(() -> new SubmodelEventSubscriber.Settings("tcp://h:1", "c", null, null, 5))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
