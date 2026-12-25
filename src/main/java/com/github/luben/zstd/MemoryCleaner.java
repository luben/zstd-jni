package com.github.luben.zstd;

import org.jetbrains.annotations.NotNull;

/**
 * Frees the native memory of an object that is dropped without being closed.
 *
 * Java 8 has no java.lang.ref.Cleaner, so this copy frees it only on close(). Java 9 and later
 * load the copy in META-INF/versions/9 instead, which also frees it some time after the object
 * becomes unreachable.
 */
final class MemoryCleaner {

    /**
     * Returns what close() runs to free the memory of {@code owner}. On Java 9 and later the same
     * action also runs some time after {@code owner} becomes unreachable, and never more than once
     * in total.
     *
     * @param owner  the object that owns the memory
     * @param action frees the memory. It must not refer to {@code owner}, or {@code owner} never
     *               becomes unreachable, and it must do nothing when it runs again, as it does on
     *               every close() here.
     */
    @NotNull
    static Runnable register(@NotNull Object owner, @NotNull Runnable action) {
        return action;
    }
}
