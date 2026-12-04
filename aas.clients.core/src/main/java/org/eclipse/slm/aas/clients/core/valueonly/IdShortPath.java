package org.eclipse.slm.aas.clients.core.valueonly;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * An idShort path such as {@code a.b[0].c}: object keys separated by dots, list indices in brackets.
 * A path may start with an index ({@code [1].c}) when the root is a list. The empty path is the root.
 */
record IdShortPath(List<Segment> segments) {

    sealed interface Segment permits Key, Index {
    }

    record Key(String name) implements Segment {
    }

    record Index(int position) implements Segment {
    }

    private static final IdShortPath ROOT = new IdShortPath(List.of());

    IdShortPath {
        segments = List.copyOf(segments);
    }

    static IdShortPath root() {
        return ROOT;
    }

    static IdShortPath parse(String path) {
        Objects.requireNonNull(path, "path");
        var segments = new ArrayList<Segment>();
        var i = 0;
        var expectKey = !path.startsWith("[");
        while (i < path.length()) {
            if (expectKey) {
                var end = i;
                while (end < path.length() && path.charAt(end) != '.' && path.charAt(end) != '[') {
                    if (path.charAt(end) == ']') {
                        throw invalid(path, "unexpected ']'");
                    }
                    end++;
                }
                if (end == i) {
                    throw invalid(path, "empty idShort");
                }
                segments.add(new Key(path.substring(i, end)));
                i = end;
                expectKey = false;
            } else if (path.charAt(i) == '[') {
                var close = path.indexOf(']', i);
                if (close < 0) {
                    throw invalid(path, "missing ']'");
                }
                var digits = path.substring(i + 1, close);
                if (digits.isEmpty() || !digits.chars().allMatch(c -> c >= '0' && c <= '9')) {
                    throw invalid(path, "index must be a non-negative number");
                }
                try {
                    segments.add(new Index(Integer.parseInt(digits)));
                } catch (NumberFormatException e) {
                    throw invalid(path, "index too large");
                }
                i = close + 1;
            } else if (path.charAt(i) == '.') {
                if (i == path.length() - 1) {
                    throw invalid(path, "empty idShort");
                }
                i++;
                expectKey = true;
            } else {
                throw invalid(path, "unexpected character '" + path.charAt(i) + "'");
            }
        }
        return new IdShortPath(segments);
    }

    private static IllegalArgumentException invalid(String path, String reason) {
        return new IllegalArgumentException("Invalid idShort path '" + path + "': " + reason);
    }

    IdShortPath key(String name) {
        var next = new ArrayList<>(segments);
        next.add(new Key(name));
        return new IdShortPath(next);
    }

    IdShortPath index(int position) {
        var next = new ArrayList<>(segments);
        next.add(new Index(position));
        return new IdShortPath(next);
    }

    @Override
    public String toString() {
        var text = new StringBuilder();
        for (var segment : segments) {
            switch (segment) {
                case Key key -> {
                    if (!text.isEmpty()) {
                        text.append('.');
                    }
                    text.append(key.name());
                }
                case Index index -> text.append('[').append(index.position()).append(']');
            }
        }
        return text.toString();
    }
}
