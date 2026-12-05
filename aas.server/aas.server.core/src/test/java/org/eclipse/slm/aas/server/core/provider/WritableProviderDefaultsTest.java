package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetKind;
import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetInformation;
import org.eclipse.slm.aas.server.core.testing.TestShells;
import org.eclipse.slm.aas.server.core.testing.TestSubmodels;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;

/** The read-modify-write defaults of {@link WritableSubmodelProvider} and {@link WritableShellProvider}. */
class WritableProviderDefaultsTest {

    private static final RequestContext CTX = RequestContext.of(org.eclipse.slm.aas.core.version.ApiVersion.V3_2);

    /** Implements only the abstract methods. */
    static final class Submodels implements WritableSubmodelProvider {

        final Map<String, Submodel> store = new ConcurrentHashMap<>();
        int puts;

        @Override
        public boolean handles(String submodelId) {
            return true;
        }

        @Override
        public Optional<Submodel> getSubmodel(String submodelId, RequestContext ctx) {
            return Optional.ofNullable(store.get(submodelId));
        }

        @Override
        public PutResult putSubmodel(String submodelId, Submodel submodel, RequestContext ctx) {
            puts++;
            return store.put(submodelId, submodel) == null ? PutResult.CREATED : PutResult.REPLACED;
        }

        @Override
        public boolean deleteSubmodel(String submodelId, RequestContext ctx) {
            return store.remove(submodelId) != null;
        }
    }

    static final class Shells implements WritableShellProvider {

        final Map<String, AssetAdministrationShell> store = new ConcurrentHashMap<>();

        @Override
        public boolean handles(String shellId) {
            return true;
        }

        @Override
        public Optional<AssetAdministrationShell> getShell(String shellId, RequestContext ctx) {
            return Optional.ofNullable(store.get(shellId));
        }

        @Override
        public PutResult putShell(String shellId, AssetAdministrationShell shell, RequestContext ctx) {
            return store.put(shellId, shell) == null ? PutResult.CREATED : PutResult.REPLACED;
        }

        @Override
        public boolean deleteShell(String shellId, RequestContext ctx) {
            return store.remove(shellId) != null;
        }
    }

    @Test
    void elementWritesReadModifyAndPutTheSubmodel() {
        var provider = new Submodels();
        var created = provider.createSubmodel(TestSubmodels.nameplate(), CTX);
        assertThat(created.getId()).isEqualTo("urn:test:sm:nameplate");
        var id = created.getId();

        assertThat(provider.createSubmodelElement(id, IdShortPath.parse("Nameplate"),
                TestSubmodels.property("Batch", DataTypeDefXsd.STRING, "B"), CTX)).hasToString("Nameplate.Batch");
        assertThat(provider.putSubmodelElement(id, IdShortPath.parse("Temperature"),
                TestSubmodels.property("Temperature", DataTypeDefXsd.DOUBLE, "30"), CTX)).isEqualTo(PutResult.REPLACED);
        assertThat(provider.deleteSubmodelElement(id, IdShortPath.parse("Limits"), CTX)).isTrue();
        assertThat(provider.deleteSubmodelElement(id, IdShortPath.parse("Limits"), CTX)).isFalse();
        assertThat(provider.deleteSubmodelElement("urn:missing", IdShortPath.parse("Limits"), CTX)).isFalse();

        var stored = provider.store.get(id);
        assertThat(IdShortPath.parse("Nameplate.Batch").find(stored)).isPresent();
        assertThat(IdShortPath.parse("Temperature").find(stored).orElseThrow()).extracting("value").isEqualTo("30");
        assertThat(IdShortPath.parse("Limits").find(stored)).isEmpty();
        assertThat(provider.puts).isEqualTo(4);
    }

    @Test
    void shellDefaultsChangeAssetInformationAndOwnReferences() {
        var provider = new Shells();
        provider.createShell(TestShells.shell("urn:aas:1", "One", "urn:sm:a"), CTX);

        provider.putAssetInformation("urn:aas:1", new DefaultAssetInformation.Builder().assetKind(AssetKind.TYPE)
                .globalAssetId("urn:asset:2").build(), CTX);
        provider.addSubmodelReference("urn:aas:1", TestShells.submodelReference("urn:sm:b"), CTX);
        assertThat(provider.deleteSubmodelReference("urn:aas:1", "urn:sm:a", CTX)).isTrue();
        assertThat(provider.deleteSubmodelReference("urn:aas:1", "urn:sm:a", CTX)).isFalse();

        var shell = provider.store.get("urn:aas:1");
        assertThat(shell.getAssetInformation().getGlobalAssetId()).isEqualTo("urn:asset:2");
        assertThat(shell.getSubmodels()).containsExactly(TestShells.submodelReference("urn:sm:b"));
    }
}
