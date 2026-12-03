package org.eclipse.slm.aas.clients.core.paging;

import java.util.Collections;
import java.util.Iterator;
import java.util.NoSuchElementException;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.function.Function;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

public final class Pages {

    private Pages() {
    }

    /**
     * Lazily streams all items, fetching the next page only when the previous one is used up.
     * No request is made until the stream is consumed.
     */
    public static <T> Stream<T> streamAll(PageRequest first, Function<PageRequest, Page<T>> fetcher) {
        Iterator<T> iterator = new Iterator<>() {
            private PageRequest next = first;
            private Iterator<T> current = Collections.emptyIterator();
            private boolean lastPageFetched = false;
            private final java.util.Set<String> requestedCursors = new java.util.HashSet<>();

            @Override
            public boolean hasNext() {
                while (!current.hasNext()) {
                    if (lastPageFetched) {
                        return false;
                    }
                    var page = fetcher.apply(next);
                    current = page.items().iterator();
                    if (page.nextCursor().isPresent()) {
                        var cursor = page.nextCursor().get();
                        if (!requestedCursors.add(cursor) || cursor.equals(next.cursor())) {
                            throw new IllegalStateException("Server returned repeated paging cursor '" + cursor + "'");
                        }
                        next = next.withCursor(cursor);
                    } else {
                        lastPageFetched = true;
                    }
                }
                return true;
            }

            @Override
            public T next() {
                if (!hasNext()) {
                    throw new NoSuchElementException();
                }
                return current.next();
            }
        };
        return StreamSupport.stream(Spliterators.spliteratorUnknownSize(iterator, Spliterator.ORDERED), false);
    }
}
