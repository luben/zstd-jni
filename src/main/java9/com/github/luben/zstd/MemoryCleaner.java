package com.github.luben.zstd;

import org.jetbrains.annotations.NotNull;

import java.lang.ref.Cleaner;

/**
 * Frees the native memory of an object that is dropped without being closed, some time after
 * the object becomes unreachable. The base copy of this class is for Java 8, which has no Cleaner.
 */
final class MemoryCleaner {

    @NotNull
    private static final Cleaner CLEANER = Cleaner.create();

    /**
     * Returns what close() runs to free the memory of {@code owner}. The same action also runs
     * some time after {@code owner} becomes unreachable, and never more than once in total.
     *
     * @param owner  the object that owns the memory
     * @param action frees the memory. It must not refer to {@code owner}, or {@code owner} never
     *               becomes unreachable.
     */
    @NotNull
    static Runnable register(@NotNull Object owner, @NotNull Runnable action) {
        return CLEANER.register(owner, action)::clean;
    }
}
