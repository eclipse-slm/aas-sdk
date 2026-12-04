package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSpecificAssetId;
import org.eclipse.slm.aas.server.core.testing.TestShells;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ShellFilterTest {

    private final org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell shell =
            TestShells.shell("urn:aas:1", "Robot");

    private static org.eclipse.digitaltwin.aas4j.v3.model.SpecificAssetId assetId(String name, String value) {
        return new DefaultSpecificAssetId.Builder().name(name).value(value).build();
    }

    @Test
    void matchesGlobalAndSpecificAssetIdsAllOfThemAndTheIdShort() {
        assertThat(ShellFilter.none().matches(shell)).isTrue();
        assertThat(ShellFilter.builder().assetIds(List.of(assetId("globalAssetId", "urn:asset:Robot"))).build()
                .matches(shell)).isTrue();
        assertThat(ShellFilter.builder().assetIds(List.of(assetId("serial", "Robot-sn"),
                assetId("globalAssetId", "urn:asset:Robot"))).idShort("Robot").build().matches(shell)).isTrue();
        assertThat(ShellFilter.builder().assetIds(List.of(assetId("serial", "Robot-sn"), assetId("serial", "other")))
                .build().matches(shell)).isFalse();
        assertThat(ShellFilter.builder().assetIds(List.of(assetId("globalAssetId", "Robot-sn"))).build()
                .matches(shell)).isFalse();
        assertThat(ShellFilter.none().withIdShort("Other").matches(shell)).isFalse();
    }

    @Test
    void buildsAndCopiesWithValueSemanticsOnNameAndValue() {
        var filter = ShellFilter.builder().assetIds(List.of(assetId("serial", "1"))).idShort("Robot").build();

        assertThat(filter).isEqualTo(ShellFilter.none().withIdShort("Robot").withAssetIds(List.of(assetId("serial", "1"))))
                .hasSameHashCodeAs(ShellFilter.none().withIdShort("Robot").withAssetIds(List.of(assetId("serial", "1"))));
        assertThat(filter.toString()).contains("serial=1").contains("Robot");
        assertThat(ShellFilter.builder().build()).isEqualTo(ShellFilter.none());
        assertThat(ShellFilter.none().isEmpty()).isTrue();
        assertThat(filter.isEmpty()).isFalse();
    }
}
