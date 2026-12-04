package org.eclipse.slm.aas.clients.core.modifier;

import org.eclipse.slm.aas.clients.core.modifier.Modifiers.Extent;
import org.eclipse.slm.aas.clients.core.modifier.Modifiers.Level;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ModifiersTest {

    @Test
    void defaultsSendNothing() {
        var defaults = Modifiers.defaults();

        assertThat(defaults.level()).isNull();
        assertThat(defaults.extent()).isNull();
        assertThat(defaults.levelParameter()).isNull();
        assertThat(defaults.extentParameter()).isNull();
        assertThat(Modifiers.defaults()).isSameAs(defaults);
    }

    @Test
    void mapsToSpecQueryValues() {
        var modifiers = Modifiers.of(Level.CORE).withExtent(Extent.WITH_BLOB_VALUE);

        assertThat(modifiers.levelParameter()).isEqualTo("core");
        assertThat(modifiers.extentParameter()).isEqualTo("withBlobValue");
        assertThat(Modifiers.of(Level.DEEP).levelParameter()).isEqualTo("deep");
        assertThat(Modifiers.of(Extent.WITHOUT_BLOB_VALUE).extentParameter()).isEqualTo("withoutBlobValue");
        assertThat(Modifiers.of(Extent.WITHOUT_BLOB_VALUE).levelParameter()).isNull();
    }

    @Test
    void isImmutableValue() {
        var core = Modifiers.of(Level.CORE);
        var both = core.withExtent(Extent.WITH_BLOB_VALUE);

        assertThat(core.extent()).isNull();
        assertThat(both).isEqualTo(new Modifiers(Level.CORE, Extent.WITH_BLOB_VALUE));
        assertThat(both.withLevel(null)).isEqualTo(Modifiers.of(Extent.WITH_BLOB_VALUE));
        assertThatThrownBy(() -> Modifiers.of((Level) null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Modifiers.of((Extent) null)).isInstanceOf(NullPointerException.class);
    }
}
