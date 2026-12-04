package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.testing.TestShells;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TypedShellProviderTest {

    static final UUID KNOWN = UUID.fromString("0f8fad5b-d9cb-469f-a165-70867728950e");

    static class ResourceShellProvider extends TypedShellProvider<UUID> {

        ResourceShellProvider() {
            super("Resource_");
        }

        @Override
        protected Optional<UUID> parseKey(String rest) {
            try {
                return Optional.of(UUID.fromString(rest));
            } catch (IllegalArgumentException e) {
                return Optional.empty();
            }
        }

        @Override
        protected String formatKey(UUID key) {
            return key.toString();
        }

        @Override
        protected Optional<AssetAdministrationShell> generate(UUID key, RequestContext ctx) {
            return key.equals(KNOWN) ? Optional.of(TestShells.shell(shellId(key), "Resource")) : Optional.empty();
        }
    }

    private final ResourceShellProvider provider = new ResourceShellProvider();
    private final RequestContext ctx = RequestContext.of(ApiVersion.V3_2);

    @Test
    void buildsAndParsesShellIds() {
        var id = provider.shellId(KNOWN);

        assertThat(id).isEqualTo("Resource_0f8fad5b-d9cb-469f-a165-70867728950e");
        assertThat(provider.idPrefix()).isEqualTo("Resource_");
        assertThat(provider.key(id)).contains(KNOWN);
        assertThat(provider.handles(id)).isTrue();
        assertThat(provider.getShell(id, ctx)).hasValueSatisfying(s -> assertThat(s.getId()).isEqualTo(id));
    }

    @Test
    void otherPrefixesInvalidKeysAndUnknownEntitiesAreNotServed() {
        assertThat(provider.handles("Device_" + KNOWN)).isFalse();
        assertThat(provider.handles("Resource_not-a-uuid")).isFalse();
        assertThat(provider.getShell("Resource_not-a-uuid", ctx)).isEmpty();
        assertThat(provider.getShell(provider.shellId(UUID.randomUUID()), ctx)).isEmpty();
        assertThat(provider.listShells(ShellFilter.none(), org.eclipse.slm.aas.core.paging.PageRequest.unpaged(), ctx)
                .items()).isEmpty();
        assertThat(provider.supportedFilters()).isEmpty();
    }

    @Test
    void rejectsBlankPrefix() {
        assertThatThrownBy(() -> new TypedShellProvider<String>("") {
            @Override
            protected Optional<String> parseKey(String rest) {
                return Optional.of(rest);
            }

            @Override
            protected String formatKey(String key) {
                return key;
            }

            @Override
            protected Optional<AssetAdministrationShell> generate(String key, RequestContext ctx) {
                return Optional.empty();
            }
        }).isInstanceOf(IllegalArgumentException.class);
    }
}
