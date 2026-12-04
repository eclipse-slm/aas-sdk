package org.eclipse.slm.aas.core.paging;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PageTest {

    @Test
    void emptyHasNoItemsAndNoNextPage() {
        Page<String> page = Page.empty();

        assertThat(page.items()).isEmpty();
        assertThat(page.nextCursor()).isEmpty();
        assertThat(page.hasNext()).isFalse();
    }

    @Test
    void lastHoldsTheItemsWithoutNextPage() {
        var page = Page.last(List.of("a", "b"));

        assertThat(page.items()).containsExactly("a", "b");
        assertThat(page.hasNext()).isFalse();
    }
}
