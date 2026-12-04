package io.github.rcrida.jcsp;

import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Runs a test's work on a thread with a 256KB stack: too small for a few thousand levels of recursion,
 * so a test that a search's depth lives on the heap fails without it at a depth cheap enough to build,
 * whatever the JVM's default stack size.
 */
public final class SmallStack {

    private static final long BYTES = 256 * 1024;

    private SmallStack() {
    }

    /** {@code work}'s result, computed on a small stack; anything it throws fails the test. */
    public static <T> T call(Callable<T> work) throws InterruptedException {
        AtomicReference<T> result = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread thread = new Thread(null, () -> {
            try {
                result.set(work.call());
            } catch (Throwable t) {
                failure.set(t);
            }
        }, "small-stack", BYTES);
        thread.start();
        thread.join();
        if (failure.get() != null) {
            throw new AssertionError("failed on a " + BYTES / 1024 + "KB stack", failure.get());
        }
        return result.get();
    }
}
