package org.eclipse.slm.aas.server.core.internal.serialization;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class EnvironmentWritersTest {

    @Test
    void loadsWritersOnlyIfTheirModuleIsPresent() {
        assertThat(EnvironmentWriters.xml()).containsInstanceOf(XmlEnvironmentWriter.class);
        assertThat(EnvironmentWriters.aasx()).containsInstanceOf(AasxEnvironmentWriter.class);
        assertThat(EnvironmentWriters.load("org.example.Missing", XmlEnvironmentWriter.class.getName())).isEmpty();
    }
}
