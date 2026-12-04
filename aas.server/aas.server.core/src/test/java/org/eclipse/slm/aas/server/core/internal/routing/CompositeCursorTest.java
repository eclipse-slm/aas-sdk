package org.eclipse.slm.aas.server.core.internal.routing;

import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CompositeCursorTest {

    @Test
    void roundTripsAllKindsIncludingInnerCursorsWithColons() {
        for (var cursor : new CompositeCursor[]{CompositeCursor.start(CompositeCursor.SHELLS, 2, "0a1b2c3d"),
                new CompositeCursor(CompositeCursor.SUBMODELS, 0, "deadbeef", CompositeCursor.Kind.NATIVE, "a:b:c"),
                new CompositeCursor(CompositeCursor.CONCEPT_DESCRIPTIONS, 1, "00000000", CompositeCursor.Kind.SDK, "urn:x:sm:9")}) {
            assertThat(cursor.encode()).matches("[A-Za-z0-9_-]+");
            assertThat(CompositeCursor.decode(cursor.encode())).isEqualTo(cursor);
        }
        assertThat(OffsetCursor.decode(OffsetCursor.encode(17))).isEqualTo(17);
        assertThat(OffsetCursor.decodeReferences(OffsetCursor.encodeReferences(3))).isEqualTo(3);
    }

    @Test
    void foreignCursorsAreBadRequests() {
        for (var invalid : new String[]{"!!", "eDox", "MTpYOlM6", "MjowOkI6", "MTowOkI6", "MjowOnh4eHh4eHh4OkI6",
                "MjowOkRFQURCRUVGOkI6", "MzpCYWQ6MDowMDAwMDAwMDpCOg"}) {
            assertThatThrownBy(() -> CompositeCursor.decode(invalid)).as(invalid)
                    .isInstanceOf(BadRequestException.class);
        }
        assertThatThrownBy(() -> OffsetCursor.decode("MTowOkI6")).isInstanceOf(BadRequestException.class);
        // the cursors of element lists and of submodel reference lists are not interchangeable
        assertThatThrownBy(() -> OffsetCursor.decodeReferences(OffsetCursor.encode(1)))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> OffsetCursor.decode(OffsetCursor.encodeReferences(1)))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void fingerprintsAreEightHexCharsOfTheProviderClassName() {
        var fingerprint = CompositeCursor.fingerprint(new org.eclipse.slm.aas.server.core.testing.TestProviders.Fixed());

        assertThat(fingerprint).matches("[0-9a-f]{8}");
        assertThat(fingerprint).isEqualTo(CompositeCursor.fingerprint(
                new org.eclipse.slm.aas.server.core.testing.TestProviders.Fixed()));
        assertThat(fingerprint).isNotEqualTo(CompositeCursor.fingerprint(
                new org.eclipse.slm.aas.server.core.testing.TestProviders.Paging()));
    }
}
