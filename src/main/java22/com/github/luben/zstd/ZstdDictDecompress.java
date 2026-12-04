package com.github.luben.zstd;

import com.github.luben.zstd.util.Native;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.ByteBuffer;
import java.lang.foreign.MemorySegment;

public class ZstdDictDecompress extends SharedDictBase {

    static {
        Native.load();
    }

    /* The sole pointer state, kept as a long: nativePtr() hands it to Zstd.loadFastDict*
     * and the contexts/streams, which take or rewrap the pointer as a long. */
    private long nativePtr = 0L;

    private ByteBuffer sharedDict = null;

    private void init(byte @NotNull [] dict, int dict_offset, int dict_size, int dictContentType) {
        nativePtr = ZstdBinding.createDDict(
                MemorySegment.ofArray(dict).asSlice(dict_offset, dict_size), dict_size, dictContentType).address();
    }

    private void initDirect(@NotNull ByteBuffer dict, int byReference, int dictContentType) {
        // ofBuffer already covers [position, limit), the range supplied by the constructor.
        MemorySegment segment = MemorySegment.ofBuffer(dict);
        ByteBuffer buf = segment.asByteBuffer();
        int dict_size = buf.remaining();
        if (dict_size <= 0){
            throw new IllegalArgumentException("dict cannot be empty.");
        }
        nativePtr = (byReference == 0
                ? ZstdBinding.createDDict(segment, dict_size, dictContentType)
                : ZstdBinding.createDDictByReference(segment, dict_size, dictContentType)).address();
    }

    private void free() {
        ZstdBinding.freeDDict(MemorySegment.ofAddress(nativePtr));
    }

    /**
     * Get the byte buffer that backs this dict, if any, or null if not backed by a byte buffer.
     */
    public @Nullable ByteBuffer getByReferenceBuffer() {
        return sharedDict;
    }

    /**
     * Convenience constructor to create a new dictionary for use with fast decompress
     *
     * @param dict buffer containing dictionary to load/parse with exact length
     */
    public ZstdDictDecompress(byte @NotNull [] dict) {
        this(dict, 0, dict.length);
    }

    /**
     * Convenience constructor to create a new dictionary for use with fast decompress
     *
     * @param dict buffer containing dictionary to load/parse with exact length
     * @param type how to interpret the content of the dictionary
     */
    public ZstdDictDecompress(byte @NotNull [] dict, @NotNull ZstdDictContentType type) {
        this(dict, 0, dict.length, type);
    }

    /**
     * Create a new dictionary for use with fast decompress
     *
     * @param dict   buffer containing dictionary
     * @param offset the offset into the buffer to read from
     * @param length number of bytes to use from the buffer
     */
    public ZstdDictDecompress(byte @NotNull [] dict, int offset, int length) {
        this(dict, offset, length, ZstdDictContentType.AUTO);
    }

    /**
     * Create a new dictionary for use with fast decompress, interpreting its content as {@code type} says.
     *
     * @param dict   buffer containing dictionary
     * @param offset the offset into the buffer to read from
     * @param length number of bytes to use from the buffer
     * @param type   how to interpret the content of the dictionary
     */
    public ZstdDictDecompress(byte @NotNull [] dict, int offset, int length, @NotNull ZstdDictContentType type) {
        java.util.Objects.requireNonNull(type, "type");
        if (offset < 0 || length < 0 || length > dict.length - offset) {
            throw new IllegalArgumentException("Invalid offset/length for dictionary buffer");
        }
        init(dict, offset, length, type.value());

        if (nativePtr == 0L) {
           throw new IllegalStateException("ZSTD_createDDict failed");
        }
        // Ensures that even if ZstdDictDecompress is created and published through a race, no thread could observe
        // nativePtr == 0.
        storeFence();
    }


    /**
     * Create a new dictionary for use with fast decompress. The provided bytebuffer is available for reuse when the method returns.
     *
     * @param dict   Direct ByteBuffer containing dictionary using position and limit to define range in buffer.
     */
    public ZstdDictDecompress(@NotNull ByteBuffer dict) {
        this(dict, false);
    }

    /**
     * Create a new dictionary for use with fast decompress.
     * If byReference is true, then the native code does not copy the data but keeps a reference to the byte buffer, which must then not be modified before this context has been closed.
     *
     * @param dict   Direct ByteBuffer containing dictionary using position and limit to define range in buffer.
     * @param byReference tell the native part to use the byte buffer directly and not copy the data when true.
     */
    public ZstdDictDecompress(@NotNull ByteBuffer dict, boolean byReference) {
        this(dict, byReference, ZstdDictContentType.AUTO);
    }

    /**
     * Create a new dictionary for use with fast decompress, interpreting its content as {@code type} says.
     * If byReference is true, then the native code does not copy the data but keeps a reference to the byte buffer, which must then not be modified before this context has been closed.
     *
     * @param dict   Direct ByteBuffer containing dictionary using position and limit to define range in buffer.
     * @param byReference tell the native part to use the byte buffer directly and not copy the data when true.
     * @param type   how to interpret the content of the dictionary
     */
    public ZstdDictDecompress(@NotNull ByteBuffer dict, boolean byReference, @NotNull ZstdDictContentType type) {
        java.util.Objects.requireNonNull(type, "type");
        if (!dict.isDirect()) {
            throw new IllegalArgumentException("dict must be a direct buffer");
        }
        initDirect(dict, byReference ? 1 : 0, type.value());
        if (nativePtr == 0L) {
           throw new IllegalStateException("ZSTD_createDDict failed");
        }
        if (byReference) {
            sharedDict = dict; // ensures the dict is not garbage collected while this object remains
        }
        // Ensures that even if ZstdDictDecompress is created and published through a race, no thread could observe
        // nativePtr == 0.
        storeFence();
    }


    /**
     * The raw {@code ZSTD_DDict*}. Package-private: it lets the JDK 22+ (FFM) variants pass the pointer to
     * {@code ZSTD_DCtx_refDDict} directly, the way the JNI code reads it off this object with {@code GetLongField}.
     */
    long nativePtr() {
        return nativePtr;
    }

    @Override
     void doClose() {
        if (nativePtr != 0) {
            free();
            nativePtr = 0;
            sharedDict = null;
        }
    }
}
