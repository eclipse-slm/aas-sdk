package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.testing.TestSubmodels;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TypedSubmodelProviderTest {

    static final UUID KNOWN = UUID.fromString("0f8fad5b-d9cb-469f-a165-70867728950e");

    static class DeviceInfoProvider extends TypedSubmodelProvider<UUID> {

        DeviceInfoProvider() {
            super("DeviceInfo-");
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
        protected Optional<Submodel> generate(UUID key, RequestContext ctx) {
            return key.equals(KNOWN) ? Optional.of(TestSubmodels.plain(submodelId(key), "DeviceInfo", null))
                    : Optional.empty();
        }
    }

    private final DeviceInfoProvider provider = new DeviceInfoProvider();
    private final RequestContext ctx = RequestContext.of(ApiVersion.V3_2);

    @Test
    void buildsAndParsesIdsWhoseKeyContainsDashes() {
        var id = provider.submodelId(KNOWN);

        assertThat(id).isEqualTo("DeviceInfo-0f8fad5b-d9cb-469f-a165-70867728950e");
        assertThat(provider.key(id)).contains(KNOWN);
        assertThat(provider.handles(id)).isTrue();
        assertThat(provider.getSubmodel(id, ctx)).hasValueSatisfying(s -> assertThat(s.getId()).isEqualTo(id));
    }

    @Test
    void otherPrefixesAndInvalidKeysAreNotHandled() {
        assertThat(provider.handles("Nameplate-" + KNOWN)).isFalse();
        assertThat(provider.handles("DeviceInfo-not-a-uuid")).isFalse();
        assertThat(provider.getSubmodel("DeviceInfo-not-a-uuid", ctx)).isEmpty();
        assertThat(provider.getSubmodel(provider.submodelId(UUID.randomUUID()), ctx)).isEmpty();
    }

    @Test
    void rejectsBlankPrefix() {
        assertThatThrownBy(() -> new TypedSubmodelProvider<String>(" ") {
            @Override
            protected Optional<String> parseKey(String rest) {
                return Optional.of(rest);
            }

            @Override
            protected String formatKey(String key) {
                return key;
            }

            @Override
            protected Optional<Submodel> generate(String key, RequestContext ctx) {
                return Optional.empty();
            }
        }).isInstanceOf(IllegalArgumentException.class);
    }
}
