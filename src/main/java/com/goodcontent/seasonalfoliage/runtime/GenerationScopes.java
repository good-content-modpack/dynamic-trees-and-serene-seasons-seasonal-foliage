package com.goodcontent.seasonalfoliage.runtime;

import java.util.ArrayDeque;
import java.util.Deque;

/** Worker-local nested ownership with a guaranteed release on thrown generation. */
final class GenerationScopes<T> {
    private final ThreadLocal<Deque<T>> frames = new ThreadLocal<>();

    void run(T frame, Runnable operation) {
        Deque<T> stack = frames.get();
        if (stack == null) { stack = new ArrayDeque<>(); frames.set(stack); }
        stack.push(frame);
        try { operation.run(); }
        finally {
            stack.pop();
            if (stack.isEmpty()) frames.remove();
        }
    }

    Deque<T> current() { return frames.get(); }
}
