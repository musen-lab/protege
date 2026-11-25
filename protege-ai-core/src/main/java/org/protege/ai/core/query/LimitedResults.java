package org.protege.ai.core.query;

import java.util.Comparator;
import java.util.List;
import java.util.TreeSet;

/** Keeps the first distinct results in a fixed order without retaining every match. */
final class LimitedResults<T> {

    private final int limit;
    private final TreeSet<T> values;
    private boolean truncated;

    LimitedResults(int limit, Comparator<? super T> order) {
        this.limit = limit;
        values = new TreeSet<>(order);
    }

    void add(T value) {
        values.add(value);
        if (values.size() > limit) {
            values.pollLast();
            truncated = true;
        }
    }

    List<T> values() {
        return List.copyOf(values);
    }

    boolean truncated() {
        return truncated;
    }
}
