package org.eclipse.slm.aas.server.core.internal.routing;

import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CompositeCursorTest {

    @Test
    void roundTripsAllKindsIncludingInnerCursorsWithColons() {
        for (var cursor : new CompositeCursor[]{CompositeCursor.start(2),
                new CompositeCursor(0, CompositeCursor.Kind.NATIVE, "a:b:c"),
                new CompositeCursor(1, CompositeCursor.Kind.SDK, "urn:x:sm:9")}) {
            assertThat(cursor.encode()).matches("[A-Za-z0-9_-]+");
            assertThat(CompositeCursor.decode(cursor.encode())).isEqualTo(cursor);
        }
        assertThat(OffsetCursor.decode(OffsetCursor.encode(17))).isEqualTo(17);
    }

    @Test
    void foreignCursorsAreBadRequests() {
        for (var invalid : new String[]{"!!", "eDox", "MTpYOlM6", "MjowOkI6"}) {
            assertThatThrownBy(() -> CompositeCursor.decode(invalid)).as(invalid)
                    .isInstanceOf(BadRequestException.class);
        }
        assertThatThrownBy(() -> OffsetCursor.decode("MTowOkI6")).isInstanceOf(BadRequestException.class);
    }
}
