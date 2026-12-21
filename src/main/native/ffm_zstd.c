/* Header constants exposed to FFM. Java reads each getter once at class
 * initialization. Keep the expressions in C so zstd upgrades and target ABI
 * changes are reflected automatically, just as in the JNI constant getters. */
#ifndef ZSTD_STATIC_LINKING_ONLY
#define ZSTD_STATIC_LINKING_ONLY
#endif
#include "zstd.h"
#ifndef ZDICT_STATIC_LINKING_ONLY
#define ZDICT_STATIC_LINKING_ONLY
#endif
#include "zstd_errors.h"
#include "zdict.h"
#include <string.h>

#if defined(_WIN32)
#  define ZSTD_JAVA_API __declspec(dllexport)
#elif defined(__GNUC__)
#  define ZSTD_JAVA_API __attribute__((visibility("default")))
#else
#  define ZSTD_JAVA_API
#endif

ZSTD_JAVA_API int zstd_java_e_continue(void) {
    return (int) ZSTD_e_continue;
}

ZSTD_JAVA_API int zstd_java_e_flush(void) {
    return (int) ZSTD_e_flush;
}

ZSTD_JAVA_API int zstd_java_e_end(void) {
    return (int) ZSTD_e_end;
}

ZSTD_JAVA_API int zstd_java_reset_session_only(void) {
    return (int) ZSTD_reset_session_only;
}

ZSTD_JAVA_API int zstd_java_reset_session_and_parameters(void) {
    return (int) ZSTD_reset_session_and_parameters;
}

ZSTD_JAVA_API int zstd_java_c_compressionLevel(void) {
    return (int) ZSTD_c_compressionLevel;
}

ZSTD_JAVA_API int zstd_java_c_contentSizeFlag(void) {
    return (int) ZSTD_c_contentSizeFlag;
}

ZSTD_JAVA_API int zstd_java_c_checksumFlag(void) {
    return (int) ZSTD_c_checksumFlag;
}

ZSTD_JAVA_API int zstd_java_c_dictIDFlag(void) {
    return (int) ZSTD_c_dictIDFlag;
}

ZSTD_JAVA_API int zstd_java_error_dictionary_wrong(void) {
    return (int) ZSTD_error_dictionary_wrong;
}

ZSTD_JAVA_API int zstd_java_error_dstSize_tooSmall(void) {
    return (int) ZSTD_error_dstSize_tooSmall;
}

ZSTD_JAVA_API int zstd_java_error_srcSize_wrong(void) {
    return (int) ZSTD_error_srcSize_wrong;
}

ZSTD_JAVA_API int zstd_java_error_no_error(void) {
    return (int) ZSTD_error_no_error;
}

ZSTD_JAVA_API int zstd_java_error_GENERIC(void) {
    return (int) ZSTD_error_GENERIC;
}

ZSTD_JAVA_API int zstd_java_error_prefix_unknown(void) {
    return (int) ZSTD_error_prefix_unknown;
}

ZSTD_JAVA_API int zstd_java_error_version_unsupported(void) {
    return (int) ZSTD_error_version_unsupported;
}

ZSTD_JAVA_API int zstd_java_error_frameParameter_unsupported(void) {
    return (int) ZSTD_error_frameParameter_unsupported;
}

ZSTD_JAVA_API int zstd_java_error_frameParameter_windowTooLarge(void) {
    return (int) ZSTD_error_frameParameter_windowTooLarge;
}

ZSTD_JAVA_API int zstd_java_error_corruption_detected(void) {
    return (int) ZSTD_error_corruption_detected;
}

ZSTD_JAVA_API int zstd_java_error_checksum_wrong(void) {
    return (int) ZSTD_error_checksum_wrong;
}

ZSTD_JAVA_API int zstd_java_error_dictionary_corrupted(void) {
    return (int) ZSTD_error_dictionary_corrupted;
}

ZSTD_JAVA_API int zstd_java_error_dictionaryCreation_failed(void) {
    return (int) ZSTD_error_dictionaryCreation_failed;
}

ZSTD_JAVA_API int zstd_java_error_parameter_unsupported(void) {
    return (int) ZSTD_error_parameter_unsupported;
}

ZSTD_JAVA_API int zstd_java_error_parameter_outOfBound(void) {
    return (int) ZSTD_error_parameter_outOfBound;
}

ZSTD_JAVA_API int zstd_java_error_tableLog_tooLarge(void) {
    return (int) ZSTD_error_tableLog_tooLarge;
}

ZSTD_JAVA_API int zstd_java_error_maxSymbolValue_tooLarge(void) {
    return (int) ZSTD_error_maxSymbolValue_tooLarge;
}

ZSTD_JAVA_API int zstd_java_error_maxSymbolValue_tooSmall(void) {
    return (int) ZSTD_error_maxSymbolValue_tooSmall;
}

ZSTD_JAVA_API int zstd_java_error_stage_wrong(void) {
    return (int) ZSTD_error_stage_wrong;
}

ZSTD_JAVA_API int zstd_java_error_init_missing(void) {
    return (int) ZSTD_error_init_missing;
}

ZSTD_JAVA_API int zstd_java_error_memory_allocation(void) {
    return (int) ZSTD_error_memory_allocation;
}

ZSTD_JAVA_API int zstd_java_error_workSpace_tooSmall(void) {
    return (int) ZSTD_error_workSpace_tooSmall;
}

ZSTD_JAVA_API int zstd_java_error_dstBuffer_null(void) {
    return (int) ZSTD_error_dstBuffer_null;
}

ZSTD_JAVA_API int zstd_java_MAGICNUMBER(void) {
    return (int) ZSTD_MAGICNUMBER;
}

ZSTD_JAVA_API int zstd_java_WINDOWLOG_MIN(void) {
    return (int) ZSTD_WINDOWLOG_MIN;
}

ZSTD_JAVA_API int zstd_java_WINDOWLOG_MAX(void) {
    return (int) ZSTD_WINDOWLOG_MAX;
}

ZSTD_JAVA_API int zstd_java_HASHLOG_MIN(void) {
    return (int) ZSTD_HASHLOG_MIN;
}

ZSTD_JAVA_API int zstd_java_HASHLOG_MAX(void) {
    return (int) ZSTD_HASHLOG_MAX;
}

ZSTD_JAVA_API int zstd_java_CHAINLOG_MIN(void) {
    return (int) ZSTD_CHAINLOG_MIN;
}

ZSTD_JAVA_API int zstd_java_CHAINLOG_MAX(void) {
    return (int) ZSTD_CHAINLOG_MAX;
}

ZSTD_JAVA_API int zstd_java_SEARCHLOG_MIN(void) {
    return (int) ZSTD_SEARCHLOG_MIN;
}

ZSTD_JAVA_API int zstd_java_SEARCHLOG_MAX(void) {
    return (int) ZSTD_SEARCHLOG_MAX;
}

ZSTD_JAVA_API int zstd_java_BLOCKSIZE_MAX(void) {
    return (int) ZSTD_BLOCKSIZE_MAX;
}

ZSTD_JAVA_API int zstd_java_CLEVEL_DEFAULT(void) {
    return (int) ZSTD_CLEVEL_DEFAULT;
}


/* Configuration parameters and values. */
ZSTD_JAVA_API int zstd_java_f_zstd1_magicless(void) {
    return (int) ZSTD_f_zstd1_magicless;
}

ZSTD_JAVA_API int zstd_java_f_zstd1(void) {
    return (int) ZSTD_f_zstd1;
}

ZSTD_JAVA_API int zstd_java_c_format(void) {
    return (int) ZSTD_c_format;
}

ZSTD_JAVA_API int zstd_java_c_nbWorkers(void) {
    return (int) ZSTD_c_nbWorkers;
}

ZSTD_JAVA_API int zstd_java_c_overlapLog(void) {
    return (int) ZSTD_c_overlapLog;
}

ZSTD_JAVA_API int zstd_java_c_jobSize(void) {
    return (int) ZSTD_c_jobSize;
}

ZSTD_JAVA_API int zstd_java_c_targetLength(void) {
    return (int) ZSTD_c_targetLength;
}

ZSTD_JAVA_API int zstd_java_c_minMatch(void) {
    return (int) ZSTD_c_minMatch;
}

ZSTD_JAVA_API int zstd_java_c_searchLog(void) {
    return (int) ZSTD_c_searchLog;
}

ZSTD_JAVA_API int zstd_java_c_chainLog(void) {
    return (int) ZSTD_c_chainLog;
}

ZSTD_JAVA_API int zstd_java_c_hashLog(void) {
    return (int) ZSTD_c_hashLog;
}

ZSTD_JAVA_API int zstd_java_c_windowLog(void) {
    return (int) ZSTD_c_windowLog;
}

ZSTD_JAVA_API int zstd_java_c_strategy(void) {
    return (int) ZSTD_c_strategy;
}

ZSTD_JAVA_API int zstd_java_d_windowLogMax(void) {
    return (int) ZSTD_d_windowLogMax;
}

ZSTD_JAVA_API int zstd_java_d_format(void) {
    return (int) ZSTD_d_format;
}

ZSTD_JAVA_API int zstd_java_rmd_refMultipleDDicts(void) {
    return (int) ZSTD_rmd_refMultipleDDicts;
}

ZSTD_JAVA_API int zstd_java_rmd_refSingleDDict(void) {
    return (int) ZSTD_rmd_refSingleDDict;
}

ZSTD_JAVA_API int zstd_java_d_refMultipleDDicts(void) {
    return (int) ZSTD_d_refMultipleDDicts;
}

ZSTD_JAVA_API int zstd_java_c_validateSequences(void) {
    return (int) ZSTD_c_validateSequences;
}

ZSTD_JAVA_API int zstd_java_c_enableSeqProducerFallback(void) {
    return (int) ZSTD_c_enableSeqProducerFallback;
}

ZSTD_JAVA_API int zstd_java_c_searchForExternalRepcodes(void) {
    return (int) ZSTD_c_searchForExternalRepcodes;
}

ZSTD_JAVA_API int zstd_java_c_enableLongDistanceMatching(void) {
    return (int) ZSTD_c_enableLongDistanceMatching;
}

ZSTD_JAVA_API int zstd_java_WINDOWLOG_LIMIT_DEFAULT(void) {
    return (int) ZSTD_WINDOWLOG_LIMIT_DEFAULT;
}

ZSTD_JAVA_API int zstd_java_ps_enable(void) {
    return (int) ZSTD_ps_enable;
}

ZSTD_JAVA_API int zstd_java_ps_disable(void) {
    return (int) ZSTD_ps_disable;
}

ZSTD_JAVA_API int zstd_java_dlm_byCopy(void) {
    return (int) ZSTD_dlm_byCopy;
}


/* JNI_ZSTD_decompressedSize (jni_zstd.c) verbatim, for FFM. The frame header
 * lives on the C stack, so Java needs no struct layout or buffer, and the
 * size_t return reproduces the JNI narrowing on 32-bit platforms. */
ZSTD_JAVA_API size_t zstd_java_decompressedSize(const void* buf, size_t bufSize, int magicless) {
    if (magicless) {
        ZSTD_frameHeader frameHeader;
        if (ZSTD_getFrameHeader_advanced(&frameHeader, buf, bufSize, ZSTD_f_zstd1_magicless) != 0) {
            return 0;
        }
        // note that skippable frames must have a magic number, so we don't need to consider that here
        return frameHeader.frameContentSize;
    }

    return ZSTD_getFrameContentSize(buf, bufSize);
}

/* Dictionary creation with a ZSTD_dictContentType_e, shared by the JNI code
 * (jni_fast_zstd.c) and FFM. byReference selects ZSTD_dlm_byRef. */

static int zstd_java_startsWithDictMagic(const void* dict, size_t dictSize) {
    const unsigned char* const p = (const unsigned char*) dict;
    if (dict == NULL || dictSize < 8) return 0; /* libzstd loads shorter dicts as raw content */
    return ((unsigned) p[0] | ((unsigned) p[1] << 8) | ((unsigned) p[2] << 16) | ((unsigned) p[3] << 24))
            == ZSTD_MAGIC_DICTIONARY;
}

/* ZSTD_createCDict_advanced* mark the CDict as created by the advanced API, so it
 * keeps the parameters chosen at creation for every input size, while
 * ZSTD_createCDict records the level and re-derives them for large inputs. To stay
 * identical to ZSTD_createCDict wherever the content type changes nothing, only a
 * raw-content dict that starts with the magic number takes the advanced path. */
ZSTD_JAVA_API ZSTD_CDict* zstd_java_createCDict(const void* dict, size_t dictSize,
                                                int byReference, int dictContentType, int level) {
    int const magic = zstd_java_startsWithDictMagic(dict, dictSize);
    if (dictContentType == ZSTD_dct_rawContent && magic) {
        ZSTD_CDict* cdict = NULL;
        ZSTD_CCtx_params* const params = ZSTD_createCCtxParams();
        if (params == NULL) return NULL;
        if (!ZSTD_isError(ZSTD_CCtxParams_init(params, level))) {
            cdict = ZSTD_createCDict_advanced2(dict, dictSize,
                    byReference ? ZSTD_dlm_byRef : ZSTD_dlm_byCopy, ZSTD_dct_rawContent,
                    params, ZSTD_defaultCMem);
        }
        ZSTD_freeCCtxParams(params);
        return cdict;
    }
    if (dictContentType == ZSTD_dct_fullDict && !magic) return NULL;
    return byReference ? ZSTD_createCDict_byReference(dict, dictSize, level)
                       : ZSTD_createCDict(dict, dictSize, level);
}

ZSTD_JAVA_API ZSTD_DDict* zstd_java_createDDict(const void* dict, size_t dictSize,
                                                int byReference, int dictContentType) {
    return ZSTD_createDDict_advanced(dict, dictSize,
            byReference ? ZSTD_dlm_byRef : ZSTD_dlm_byCopy,
            (ZSTD_dictContentType_e) dictContentType, ZSTD_defaultCMem);
}


/* Trampolines for the libzstd/libzdict functions the FFM bindings call. Each has
 * the signature of the function it forwards to, under the zstd_java_ prefix. */

/* Not a plain trampoline: ZDICT_trainFromBuffer() with a compressionLevel (0 means default),
 * using its d=8, steps=4 fastCover setup, as jni_zdict.c does. */
ZSTD_JAVA_API size_t zstd_java_trainFromBuffer(void* dictBuffer, size_t dictBufferCapacity, const void* samplesBuffer, const size_t* samplesSizes, unsigned nbSamples, int compressionLevel) {
    ZDICT_fastCover_params_t params;
    memset(&params, 0, sizeof(params));
    params.d = 8;
    params.steps = 4;
    params.zParams.compressionLevel = compressionLevel;
    return ZDICT_optimizeTrainFromBuffer_fastCover(dictBuffer, dictBufferCapacity, samplesBuffer, samplesSizes, nbSamples, &params);
}

ZSTD_JAVA_API size_t zstd_java_trainFromBuffer_legacy(void* dictBuffer, size_t dictBufferCapacity, const void* samplesBuffer, const size_t* samplesSizes, unsigned nbSamples, ZDICT_legacy_params_t parameters) {
    return ZDICT_trainFromBuffer_legacy(dictBuffer, dictBufferCapacity, samplesBuffer, samplesSizes, nbSamples, parameters);
}

ZSTD_JAVA_API size_t zstd_java_CCtx_loadDictionary(ZSTD_CCtx* cctx, const void* dict, size_t dictSize) {
    return ZSTD_CCtx_loadDictionary(cctx, dict, dictSize);
}

ZSTD_JAVA_API size_t zstd_java_CCtx_loadDictionary_advanced(ZSTD_CCtx* cctx, const void* dict, size_t dictSize, ZSTD_dictLoadMethod_e dictLoadMethod, ZSTD_dictContentType_e dictContentType) {
    return ZSTD_CCtx_loadDictionary_advanced(cctx, dict, dictSize, dictLoadMethod, dictContentType);
}

ZSTD_JAVA_API size_t zstd_java_CCtx_refCDict(ZSTD_CCtx* cctx, const ZSTD_CDict* cdict) {
    return ZSTD_CCtx_refCDict(cctx, cdict);
}

ZSTD_JAVA_API size_t zstd_java_CCtx_reset(ZSTD_CCtx* cctx, ZSTD_ResetDirective reset) {
    return ZSTD_CCtx_reset(cctx, reset);
}

ZSTD_JAVA_API size_t zstd_java_CCtx_setParameter(ZSTD_CCtx* cctx, ZSTD_cParameter param, int value) {
    return ZSTD_CCtx_setParameter(cctx, param, value);
}

ZSTD_JAVA_API size_t zstd_java_CCtx_setPledgedSrcSize(ZSTD_CCtx* cctx, unsigned long long pledgedSrcSize) {
    return ZSTD_CCtx_setPledgedSrcSize(cctx, pledgedSrcSize);
}

ZSTD_JAVA_API size_t zstd_java_compress2(ZSTD_CCtx* cctx, void* dst, size_t dstCapacity, const void* src, size_t srcSize) {
    return ZSTD_compress2(cctx, dst, dstCapacity, src, srcSize);
}

ZSTD_JAVA_API size_t zstd_java_compressBound(size_t srcSize) {
    return ZSTD_compressBound(srcSize);
}

ZSTD_JAVA_API size_t zstd_java_compressStream2_simpleArgs(ZSTD_CCtx* cctx, void* dst, size_t dstCapacity, size_t* dstPos, const void* src, size_t srcSize, size_t* srcPos, ZSTD_EndDirective endOp) {
    return ZSTD_compressStream2_simpleArgs(cctx, dst, dstCapacity, dstPos, src, srcSize, srcPos, endOp);
}

ZSTD_JAVA_API ZSTD_CCtx* zstd_java_createCCtx(void) {
    return ZSTD_createCCtx();
}

ZSTD_JAVA_API ZSTD_CStream* zstd_java_createCStream(void) {
    return ZSTD_createCStream();
}

ZSTD_JAVA_API ZSTD_DCtx* zstd_java_createDCtx(void) {
    return ZSTD_createDCtx();
}

ZSTD_JAVA_API ZSTD_DStream* zstd_java_createDStream(void) {
    return ZSTD_createDStream();
}

ZSTD_JAVA_API size_t zstd_java_CStreamOutSize(void) {
    return ZSTD_CStreamOutSize();
}

ZSTD_JAVA_API size_t zstd_java_DCtx_loadDictionary(ZSTD_DCtx* dctx, const void* dict, size_t dictSize) {
    return ZSTD_DCtx_loadDictionary(dctx, dict, dictSize);
}

ZSTD_JAVA_API size_t zstd_java_DCtx_loadDictionary_advanced(ZSTD_DCtx* dctx, const void* dict, size_t dictSize, ZSTD_dictLoadMethod_e dictLoadMethod, ZSTD_dictContentType_e dictContentType) {
    return ZSTD_DCtx_loadDictionary_advanced(dctx, dict, dictSize, dictLoadMethod, dictContentType);
}

ZSTD_JAVA_API size_t zstd_java_DCtx_refDDict(ZSTD_DCtx* dctx, const ZSTD_DDict* ddict) {
    return ZSTD_DCtx_refDDict(dctx, ddict);
}

ZSTD_JAVA_API size_t zstd_java_DCtx_reset(ZSTD_DCtx* dctx, ZSTD_ResetDirective reset) {
    return ZSTD_DCtx_reset(dctx, reset);
}

ZSTD_JAVA_API size_t zstd_java_DCtx_setParameter(ZSTD_DCtx* dctx, ZSTD_dParameter param, int value) {
    return ZSTD_DCtx_setParameter(dctx, param, value);
}

ZSTD_JAVA_API size_t zstd_java_decompress(void* dst, size_t dstCapacity, const void* src, size_t compressedSize) {
    return ZSTD_decompress(dst, dstCapacity, src, compressedSize);
}

ZSTD_JAVA_API size_t zstd_java_decompressDCtx(ZSTD_DCtx* dctx, void* dst, size_t dstCapacity, const void* src, size_t srcSize) {
    return ZSTD_decompressDCtx(dctx, dst, dstCapacity, src, srcSize);
}

ZSTD_JAVA_API size_t zstd_java_decompressStream_simpleArgs(ZSTD_DCtx* dctx, void* dst, size_t dstCapacity, size_t* dstPos, const void* src, size_t srcSize, size_t* srcPos) {
    return ZSTD_decompressStream_simpleArgs(dctx, dst, dstCapacity, dstPos, src, srcSize, srcPos);
}

ZSTD_JAVA_API size_t zstd_java_DStreamInSize(void) {
    return ZSTD_DStreamInSize();
}

ZSTD_JAVA_API size_t zstd_java_DStreamOutSize(void) {
    return ZSTD_DStreamOutSize();
}

ZSTD_JAVA_API size_t zstd_java_findFrameCompressedSize(const void* src, size_t srcSize) {
    return ZSTD_findFrameCompressedSize(src, srcSize);
}

ZSTD_JAVA_API size_t zstd_java_freeCCtx(ZSTD_CCtx* cctx) {
    return ZSTD_freeCCtx(cctx);
}

ZSTD_JAVA_API size_t zstd_java_freeCDict(ZSTD_CDict* CDict) {
    return ZSTD_freeCDict(CDict);
}

ZSTD_JAVA_API size_t zstd_java_freeCStream(ZSTD_CStream* zcs) {
    return ZSTD_freeCStream(zcs);
}

ZSTD_JAVA_API size_t zstd_java_freeDCtx(ZSTD_DCtx* dctx) {
    return ZSTD_freeDCtx(dctx);
}

ZSTD_JAVA_API size_t zstd_java_freeDDict(ZSTD_DDict* ddict) {
    return ZSTD_freeDDict(ddict);
}

ZSTD_JAVA_API unsigned zstd_java_getDictID_fromDict(const void* dict, size_t dictSize) {
    return ZSTD_getDictID_fromDict(dict, dictSize);
}

ZSTD_JAVA_API unsigned zstd_java_getDictID_fromFrame(const void* src, size_t srcSize) {
    return ZSTD_getDictID_fromFrame(src, srcSize);
}

ZSTD_JAVA_API ZSTD_ErrorCode zstd_java_getErrorCode(size_t functionResult) {
    return ZSTD_getErrorCode(functionResult);
}

ZSTD_JAVA_API const char* zstd_java_getErrorName(size_t result) {
    return ZSTD_getErrorName(result);
}

ZSTD_JAVA_API ZSTD_frameProgression zstd_java_getFrameProgression(const ZSTD_CCtx* cctx) {
    return ZSTD_getFrameProgression(cctx);
}

ZSTD_JAVA_API size_t zstd_java_initCStream(ZSTD_CStream* zcs, int compressionLevel) {
    return ZSTD_initCStream(zcs, compressionLevel);
}

ZSTD_JAVA_API size_t zstd_java_initDStream(ZSTD_DStream* zds) {
    return ZSTD_initDStream(zds);
}

ZSTD_JAVA_API unsigned zstd_java_isError(size_t result) {
    return ZSTD_isError(result);
}

ZSTD_JAVA_API int zstd_java_maxCLevel(void) {
    return ZSTD_maxCLevel();
}

ZSTD_JAVA_API int zstd_java_minCLevel(void) {
    return ZSTD_minCLevel();
}

ZSTD_JAVA_API void zstd_java_registerSequenceProducer(ZSTD_CCtx* cctx, void* sequenceProducerState, ZSTD_sequenceProducer_F sequenceProducer) {
    ZSTD_registerSequenceProducer(cctx, sequenceProducerState, sequenceProducer);
}
