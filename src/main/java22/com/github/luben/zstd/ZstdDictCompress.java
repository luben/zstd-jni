package com.github.luben.zstd;

import com.github.luben.zstd.util.Native;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.ByteBuffer;
import java.lang.foreign.MemorySegment;

public class ZstdDictCompress extends SharedDictBase {

    static {
        Native.load();
    }

    /* The sole pointer state, kept as a long: nativePtr() hands it to Zstd.loadFastDict*
     * and the contexts/streams, which take or rewrap the pointer as a long. */
    private long nativePtr = 0;

    private ByteBuffer sharedDict = null;

    private int level = Zstd.defaultCompressionLevel();

    private void init(byte @NotNull [] dict, int dict_offset, int dict_size, int level, int dictContentType) {
        nativePtr = ZstdBinding.createCDict(
                MemorySegment.ofArray(dict).asSlice(dict_offset, dict_size), dict_size, level, dictContentType)
                .address();
    }

    private void initDirect(@NotNull ByteBuffer dict, int level, int byReference, int dictContentType) {
        // ofBuffer already covers [position, limit), the range supplied by the constructor.
        MemorySegment segment = MemorySegment.ofBuffer(dict);
        ByteBuffer buf = segment.asByteBuffer();
        int dict_size = buf.remaining();
        if (dict_size < 0) {
            throw new IllegalArgumentException("dict cannot be empty.");
        }
        nativePtr = (byReference == 0
                ? ZstdBinding.createCDict(segment, dict_size, level, dictContentType)
                : ZstdBinding.createCDictByReference(segment, dict_size, level, dictContentType)).address();
    }

    private void free() {
        ZstdBinding.freeCDict(MemorySegment.ofAddress(nativePtr));
    }

    /**
     * Get the byte buffer that backs this dict, if any, or null if not backed by a byte buffer.
     */
    public @Nullable ByteBuffer getByReferenceBuffer() {
        return sharedDict;
    }

    /**
     * Convenience constructor to create a new dictionary for use with fast compress
     *
     * @param dict  buffer containing dictionary to load/parse with exact length
     * @param level compression level
     */
    public ZstdDictCompress(byte @NotNull [] dict, int level) {
        this(dict, 0, dict.length, level);
    }

    /**
     * Convenience constructor to create a new dictionary for use with fast compress
     *
     * @param dict  buffer containing dictionary to load/parse with exact length
     * @param level compression level
     * @param type  how to interpret the content of the dictionary
     */
    public ZstdDictCompress(byte @NotNull [] dict, int level, @NotNull ZstdDictContentType type) {
        this(dict, 0, dict.length, level, type);
    }

    /**
     * Create a new dictionary for use with fast compress
     *
     * @param dict   buffer containing dictionary
     * @param offset the offset into the buffer to read from
     * @param length number of bytes to use from the buffer
     * @param level  compression level
     */
    public ZstdDictCompress(byte @NotNull [] dict, int offset, int length, int level) {
        this(dict, offset, length, level, ZstdDictContentType.AUTO);
    }

    /**
     * Create a new dictionary for use with fast compress, interpreting its content as {@code type} says.
     * A {@link ZstdDictContentType#RAW_CONTENT} dictionary that starts with the dictionary magic number
     * is created with libzstd's advanced API, which fixes the compression parameters for {@code level}
     * when the dictionary is created rather than adjusting them to the size of each input.
     *
     * @param dict   buffer containing dictionary
     * @param offset the offset into the buffer to read from
     * @param length number of bytes to use from the buffer
     * @param level  compression level
     * @param type   how to interpret the content of the dictionary
     */
    public ZstdDictCompress(byte @NotNull [] dict, int offset, int length, int level,
                            @NotNull ZstdDictContentType type) {
        java.util.Objects.requireNonNull(type, "type");
        this.level = level;
        if (dict.length - offset < 0) {
            throw new IllegalArgumentException("Dictionary buffer is too short");
        }
        if (offset < 0 || length < 0 || length > dict.length - offset) {
            throw new IllegalArgumentException("Invalid offset/length for dictionary buffer");
        }
        init(dict, offset, length, level, type.value());

        if (0 == nativePtr) {
            throw new IllegalStateException("ZSTD_createCDict failed");
        }
        // Ensures that even if ZstdDictCompress is created and published through a race, no thread could observe
        // nativePtr == 0.
        storeFence();
    }

    /**
     * Create a new dictionary for use with fast compress. The provided bytebuffer is available for reuse when the method returns.
     *
     * @param dict   Direct ByteBuffer containing dictionary using position and limit to define range in buffer.
     * @param level  compression level
     */
    public ZstdDictCompress(@NotNull ByteBuffer dict, int level) {
        this(dict, level, false);
    }

    /**
     * Create a new dictionary for use with fast compress.
     * If byReference is true, then the native code does not copy the data but keeps a reference to the byte buffer, which must then not be modified before this context has been closed.
     *
     * @param dict   Direct ByteBuffer containing dictionary using position and limit to define range in buffer.
     * @param level  compression level
     * @param byReference tell the native part to use the byte buffer directly and not copy the data when true.
     */
    public ZstdDictCompress(@NotNull ByteBuffer dict, int level, boolean byReference) {
        this(dict, level, byReference, ZstdDictContentType.AUTO);
    }

    /**
     * Create a new dictionary for use with fast compress, interpreting its content as {@code type} says.
     * If byReference is true, then the native code does not copy the data but keeps a reference to the byte buffer, which must then not be modified before this context has been closed.
     * A {@link ZstdDictContentType#RAW_CONTENT} dictionary that starts with the dictionary magic number
     * is created with libzstd's advanced API, which fixes the compression parameters for {@code level}
     * when the dictionary is created rather than adjusting them to the size of each input.
     *
     * @param dict   Direct ByteBuffer containing dictionary using position and limit to define range in buffer.
     * @param level  compression level
     * @param byReference tell the native part to use the byte buffer directly and not copy the data when true.
     * @param type   how to interpret the content of the dictionary
     */
    public ZstdDictCompress(@NotNull ByteBuffer dict, int level, boolean byReference,
                            @NotNull ZstdDictContentType type) {
        java.util.Objects.requireNonNull(type, "type");
        this.level = level;
        if (!dict.isDirect()) {
            throw new IllegalArgumentException("dict must be a direct buffer");
        }
        initDirect(dict, level, byReference ? 1 : 0, type.value());

        if (nativePtr == 0L) {
           throw new IllegalStateException("ZSTD_createCDict failed");
        }
        if (byReference) {
            sharedDict = dict; // ensures the dict is not garbage collected while this object remains.
        }
        // Ensures that even if ZstdDictCompress is created and published through a race, no thread could observe
        // nativePtr == 0.
        storeFence();
    }


    int level() {
        return level;
    }

    /**
     * The raw {@code ZSTD_CDict*}. Package-private: it lets the JDK 22+ (FFM) variants pass the pointer to
     * {@code ZSTD_CCtx_refCDict} directly, the way the JNI code reads it off this object with {@code GetLongField}.
     */
    long nativePtr() {
        return nativePtr;
    }

    @Override
    void  doClose() {
        if (nativePtr != 0) {
            free();
            nativePtr = 0;
            sharedDict = null;
        }
    }
}
