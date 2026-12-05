package io.github.seechinsu.servicemesh.pricing;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Collections;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class AttemptTrackerTest {

    @Test
    void evictsOldestEntriesAtCapacity() {
        AttemptTracker tracker = new AttemptTracker(2);
        assertEquals(1, tracker.nextAttempt("GetRetryPrice", "oldest"));
        assertEquals(1, tracker.nextAttempt("GetRetryPrice", "middle"));
        assertEquals(1, tracker.nextAttempt("GetRetryPrice", "newest"));
        assertEquals(2, tracker.nextAttempt("GetRetryPrice", "middle"));
        assertEquals(1, tracker.nextAttempt("GetRetryPrice", "oldest"));
        assertEquals(2, tracker.nextAttempt("GetRetryPrice", "newest"));
        assertEquals(1, tracker.nextAttempt("GetRetryPrice", "middle"));
    }

    @Test
    void assignsDistinctAttemptsToConcurrentCallsForTheSameKey() throws Exception {
        AttemptTracker tracker = new AttemptTracker(2);
        Callable<Integer> call = () -> tracker.nextAttempt("GetRetryPrice", "same-id");
        try (var executor = Executors.newFixedThreadPool(4)) {
            var assigned = executor.invokeAll(Collections.nCopies(100, call)).stream()
                    .map(Future::resultNow).sorted().toList();
            assertEquals(IntStream.rangeClosed(1, 100).boxed().toList(), assigned);
        }
    }
}
