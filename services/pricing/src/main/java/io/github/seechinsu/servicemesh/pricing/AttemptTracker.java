package io.github.seechinsu.servicemesh.pricing;

import java.util.LinkedHashMap;

final class AttemptTracker {

    private final int maxEntries;
    private final LinkedHashMap<Key, Integer> attempts = new LinkedHashMap<>();

    AttemptTracker(int maxEntries) {
        this.maxEntries = maxEntries;
    }

    synchronized int nextAttempt(String methodName, String demoId) {
        int attempt = attempts.merge(new Key(methodName, demoId), 1,
                (previous, one) -> previous == Integer.MAX_VALUE ? previous : previous + one);
        if (attempts.size() > maxEntries) {
            attempts.pollFirstEntry(); // Insertion order: evict the oldest demo entry.
        }
        return attempt;
    }

    private record Key(String methodName, String demoId) {
    }
}
