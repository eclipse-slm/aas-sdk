package org.eclipse.slm.aas.clients.discovery;

import org.eclipse.slm.aas.clients.core.profile.ProfileUri;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.eclipse.slm.aas.clients.discovery.AasDiscoveryOperation.*;

class AasDiscoveryProfileTest {

    @Test
    void catalogCoversAllVersions() {
        assertThat(Arrays.stream(AasDiscoveryProfile.values()).map(AasDiscoveryProfile::uri)).containsExactly(
                "https://admin-shell.io/aas/API/3/0/DiscoveryServiceSpecification/SSP-001",
                "https://admin-shell.io/aas/API/3/1/DiscoveryServiceSpecification/SSP-001",
                "https://admin-shell.io/aas/API/3/1/DiscoveryServiceSpecification/SSP-002",
                "https://admin-shell.io/aas/API/3/2/DiscoveryServiceSpecification/SSP-001",
                "https://admin-shell.io/aas/API/3/2/DiscoveryServiceSpecification/SSP-002");
    }

    @Test
    void fullProfileV30HasNoSearch() {
        assertThat(AasDiscoveryProfile.SSP_001_V3_0.operations()).containsExactlyInAnyOrder(
                GET_ALL_SHELL_IDS_BY_ASSET_LINK, GET_ALL_ASSET_LINKS_BY_ID, POST_ALL_ASSET_LINKS_BY_ID,
                DELETE_ALL_ASSET_LINKS_BY_ID);
    }

    @Test
    void fullProfileFromV31AddsSearch() {
        assertThat(AasDiscoveryProfile.SSP_001_V3_1.operations()).containsExactlyInAnyOrder(
                GET_ALL_SHELL_IDS_BY_ASSET_LINK, SEARCH_ALL_SHELL_IDS_BY_ASSET_LINK, GET_ALL_ASSET_LINKS_BY_ID,
                POST_ALL_ASSET_LINKS_BY_ID, DELETE_ALL_ASSET_LINKS_BY_ID);
        assertThat(AasDiscoveryProfile.SSP_001_V3_2.operations()).isEqualTo(AasDiscoveryProfile.SSP_001_V3_1.operations());
    }

    @Test
    void readProfileSearchesAndReadsLinks() {
        assertThat(AasDiscoveryProfile.SSP_002_V3_1.operations())
                .containsExactlyInAnyOrder(SEARCH_ALL_SHELL_IDS_BY_ASSET_LINK, GET_ALL_ASSET_LINKS_BY_ID);
        assertThat(AasDiscoveryProfile.SSP_002_V3_2.operations()).isEqualTo(AasDiscoveryProfile.SSP_002_V3_1.operations());
    }

    @Test
    void searchNeedsV31() {
        assertThat(SEARCH_ALL_SHELL_IDS_BY_ASSET_LINK.since()).isEqualTo(ApiVersion.V3_1);
        assertThat(GET_ALL_SHELL_IDS_BY_ASSET_LINK.since()).isEqualTo(ApiVersion.V3_0);
        assertThat(POST_ALL_ASSET_LINKS_BY_ID.since()).isEqualTo(ApiVersion.V3_0);
    }

    @Test
    void matchesParsedUri() {
        var uri = ProfileUri.parse("https://admin-shell.io/aas/API/3/0/DiscoveryServiceSpecification/SSP-001")
                .orElseThrow();

        assertThat(Arrays.stream(AasDiscoveryProfile.values()).filter(p -> p.matches(uri)))
                .containsExactly(AasDiscoveryProfile.SSP_001_V3_0);
    }
}
