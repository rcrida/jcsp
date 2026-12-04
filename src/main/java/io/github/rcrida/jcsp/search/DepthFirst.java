package io.github.rcrida.jcsp.search;

import org.jspecify.annotations.NonNull;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.function.Consumer;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * A depth-first search whose levels are streams, walked with an explicit stack so that its depth is
 * bounded by the heap rather than the thread's stack.
 * <p>
 * A search written as one {@code flatMap} per level runs each subtree inside the frames of every level
 * above it, about fifteen frames a level, and overflows a default stack a few thousand decisions deep.
 * Here a level yields {@link Step}s instead: a value it {@linkplain #found found}, or the stream of a
 * level to {@linkplain #descend descend} into, which {@link #flatten} pushes rather than recursing into.
 * Each level is still pulled one step at a time, so its side effects run in the order a {@code flatMap}
 * would run them, and each is {@linkplain Stream#close() closed} when exhausted, exactly as {@code
 * flatMap} closes a mapped stream. Levels still open when the flattened stream is closed, or when a
 * level throws, are closed innermost first.
 */
public final class DepthFirst {

    private DepthFirst() {
    }

    /** What a level yields: a value, or a level below it. */
    public sealed interface Step<T> permits Found, Descend {
    }

    /** A value the search has found. */
    public record Found<T>(@NonNull T value) implements Step<T> {
    }

    /** A level to search before the rest of the level that yielded it. */
    public record Descend<T>(@NonNull Stream<Step<T>> level) implements Step<T> {
    }

    /** A {@link Found} step. */
    public static <T> Step<T> found(@NonNull T value) {
        return new Found<>(value);
    }

    /** A {@link Descend} step. */
    public static <T> Step<T> descend(@NonNull Stream<Step<T>> level) {
        return new Descend<>(level);
    }

    /** The values found below {@code root}, in depth-first order, lazily. */
    public static <T> Stream<T> flatten(@NonNull Stream<Step<T>> root) {
        Walk<T> walk = new Walk<>(root);
        return StreamSupport.stream(walk, false).onClose(walk::close);
    }

    private static final class Walk<T> extends Spliterators.AbstractSpliterator<T> {

        private record Level<T>(Stream<Step<T>> stream, Iterator<Step<T>> steps) {
        }

        private final Deque<Level<T>> levels = new ArrayDeque<>();

        Walk(Stream<Step<T>> root) {
            super(Long.MAX_VALUE, Spliterator.ORDERED | Spliterator.NONNULL);
            push(root);
        }

        @Override
        public boolean tryAdvance(Consumer<? super T> action) {
            try {
                while (!levels.isEmpty()) {
                    Level<T> top = levels.peek();
                    if (!top.steps().hasNext()) {
                        levels.pop();
                        top.stream().close();
                        continue;
                    }
                    switch (top.steps().next()) {
                        case Found<T>(T value) -> {
                            action.accept(value);
                            return true;
                        }
                        case Descend<T>(Stream<Step<T>> level) -> push(level);
                    }
                }
                return false;
            } catch (RuntimeException | Error e) {
                close();
                throw e;
            }
        }

        private void push(Stream<Step<T>> level) {
            levels.push(new Level<>(level, level.iterator()));
        }

        void close() {
            while (!levels.isEmpty()) {
                levels.pop().stream().close();
            }
        }
    }
}
