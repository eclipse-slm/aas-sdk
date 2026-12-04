package org.eclipse.slm.aas.clients.core.http;

import org.eclipse.slm.aas.clients.core.modifier.Modifiers;
import org.eclipse.slm.aas.clients.core.modifier.Modifiers.Extent;
import org.eclipse.slm.aas.clients.core.modifier.Modifiers.Level;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ModifierChecksTest {

    @Test
    void checkAcceptsAllowedModifiers() {
        var modifiers = Modifiers.of(Level.CORE).withExtent(Extent.WITH_BLOB_VALUE);

        assertThat(ModifierChecks.check(modifiers, "GET /submodel", EnumSet.allOf(Level.class), true))
                .isSameAs(modifiers);
        assertThat(ModifierChecks.check(Modifiers.defaults(), "GET /submodel/$metadata", Set.of(), false))
                .isEqualTo(Modifiers.defaults());
    }

    @Test
    void checkRejectsNull() {
        assertThatThrownBy(() -> ModifierChecks.check(null, "GET /submodel", Set.of(), false))
                .isInstanceOf(NullPointerException.class).hasMessage("modifiers");
    }

    @Test
    void checkRejectsModifiersTheEndpointDoesNotAccept() {
        assertThatThrownBy(() -> ModifierChecks.check(Modifiers.of(Extent.WITH_BLOB_VALUE), "GET /submodel/$path",
                EnumSet.allOf(Level.class), false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("GET /submodel/$path does not accept extent=withBlobValue");
        assertThatThrownBy(() -> ModifierChecks.check(Modifiers.of(Level.DEEP), "GET /submodel/$reference",
                Set.of(Level.CORE), false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("GET /submodel/$reference does not accept level=deep; allowed: [core]");
        assertThatThrownBy(() -> ModifierChecks.check(Modifiers.of(Level.CORE), "GET /submodel/$metadata",
                Set.of(), false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("GET /submodel/$metadata does not accept level=core");
    }
}
