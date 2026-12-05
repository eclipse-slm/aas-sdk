package org.eclipse.slm.aas.server.core.internal.handler;

import org.eclipse.slm.aas.server.core.internal.handler.ServiceReads.Format;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;

class ServiceReadsFormatTest {

    private static final Predicate<Format> ALL = format -> true;
    private static final Predicate<Format> JSON_ONLY = format -> format == Format.JSON;

    @Test
    void ranksByQualityThenOrder() {
        assertThat(ServiceReads.format(List.of(), ALL)).contains(Format.JSON);
        assertThat(ServiceReads.format(List.of("application/xml, application/json;q=0.5"), ALL)).contains(Format.XML);
        assertThat(ServiceReads.format(List.of("application/aas+zip"), ALL)).contains(Format.AASX);
        assertThat(ServiceReads.format(List.of("text/plain"), ALL)).isEmpty();
    }

    @Test
    void unavailableFormatsAreDroppedBeforeTheRanking() {
        assertThat(ServiceReads.format(List.of("application/xml, application/json;q=0.5"), JSON_ONLY))
                .contains(Format.JSON);
        assertThat(ServiceReads.format(List.of("application/aas+zip, */*;q=0.1"), JSON_ONLY)).contains(Format.JSON);
        assertThat(ServiceReads.format(List.of("application/xml"), JSON_ONLY)).isEmpty();
        assertThat(ServiceReads.format(List.of("application/xml, application/json;q=0"), JSON_ONLY)).isEmpty();
    }

    @Test
    void theWritersOfThisBuildAreAvailable() {
        assertThat(ServiceReads.writerAvailable(Format.JSON)).isTrue();
        assertThat(ServiceReads.writerAvailable(Format.XML)).isTrue();
        assertThat(ServiceReads.writerAvailable(Format.AASX)).isTrue();
    }
}
