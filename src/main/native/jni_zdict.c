#ifndef ZDICT_STATIC_LINKING_ONLY
#define ZDICT_STATIC_LINKING_ONLY
#endif
#include <jni.h>
#include <zdict.h>
#include <zstd_errors.h>
#include <stdlib.h>
#include <string.h>

/* ZDICT_trainFromBuffer() with a caller-chosen compression level (0 means default):
 * same d=8, steps=4 fastCover setup as upstream, which hardcodes ZSTD_CLEVEL_DEFAULT. */
static size_t trainFromBuffer_level(void *dict_buff, size_t dict_capacity, const void *samples_buffer,
                                    const size_t *samples_sizes, unsigned num_samples, int compressionLevel) {
    ZDICT_fastCover_params_t params;
    memset(&params, 0, sizeof(params));
    params.d = 8;
    params.steps = 4;
    params.zParams.compressionLevel = compressionLevel;
    return ZDICT_optimizeTrainFromBuffer_fastCover(dict_buff, dict_capacity, samples_buffer,
                                                   samples_sizes, num_samples, &params);
}

JNIEXPORT jlong Java_com_github_luben_zstd_Zstd_trainFromBuffer0
  (JNIEnv *env, jclass obj, jobjectArray samples, jbyteArray dictBuffer, jboolean legacy, jint compressionLevel) {
    if (dictBuffer == NULL) return -ZSTD_error_dictionary_wrong;
    size_t size = -ZSTD_error_memory_allocation;
    jsize num_samples = (*env)->GetArrayLength(env, samples);
    size_t *samples_sizes = malloc(sizeof(size_t) * num_samples);
    if (!samples_sizes) {
        jclass eClass = (*env)->FindClass(env, "java/lang/OutOfMemoryError");
        (*env)->ThrowNew(env, eClass, "native heap");
        goto E1;
    }
    size_t samples_buffer_size = 0;
    for (int i = 0; i < num_samples; i++) {
        jbyteArray sample = (*env)->GetObjectArrayElement(env, samples, i);
        if (sample == NULL) {
            goto E2;
        }
        jsize length = (*env)->GetArrayLength(env, sample);
        (*env)->DeleteLocalRef(env, sample);
        samples_sizes[i] = length;
        samples_buffer_size += length;
    }
    void *samples_buffer = malloc(samples_buffer_size);
    if (!samples_buffer) {
        jclass eClass = (*env)->FindClass(env, "java/lang/OutOfMemoryError");
        (*env)->ThrowNew(env, eClass, "native heap");
        goto E2;
    }
    size_t cursor = 0;
    for (int i = 0; i < num_samples; i++) {
        jbyteArray sample = (*env)->GetObjectArrayElement(env, samples, i);
        jsize length = (*env)->GetArrayLength(env, sample);
        // sample concurrently modified in place - guard agains buffer overflow
        if (length > samples_buffer_size - cursor) {
            jclass eClass = (*env)->FindClass(env, "java/lang/RuntimeException");
            (*env)->ThrowNew(env, eClass, "concurrent modification of samples");
            goto E3;
        }
        (*env)->GetByteArrayRegion(env, sample, 0, length, (jbyte*)(((char *)samples_buffer) + cursor));
        (*env)->DeleteLocalRef(env, sample);
        cursor += length;
    }
    size_t dict_capacity = (*env)->GetArrayLength(env, dictBuffer);
    void *dict_buff =  (*env)->GetPrimitiveArrayCritical(env, dictBuffer, NULL);
    if (dict_buff == NULL) {
        goto E3;
    }

    if (legacy == JNI_TRUE) {
        ZDICT_legacy_params_t params;
        memset(&params,0,sizeof(params));
        params.zParams.compressionLevel = compressionLevel;
        size = ZDICT_trainFromBuffer_legacy(dict_buff, dict_capacity, samples_buffer, samples_sizes, num_samples, params);
    } else {
        size = trainFromBuffer_level(dict_buff, dict_capacity, samples_buffer, samples_sizes, num_samples, compressionLevel);
    }
    (*env)->ReleasePrimitiveArrayCritical(env, dictBuffer, dict_buff, 0);

E3: free(samples_buffer);
E2: free(samples_sizes);
E1: return size;
}

JNIEXPORT jlong Java_com_github_luben_zstd_Zstd_trainFromBufferDirect0
  (JNIEnv *env, jclass obj, jobject samples, jintArray sampleSizes, jobject dictBuffer, jboolean legacy, jint compressionLevel) {

    size_t size = -ZSTD_error_memory_allocation;
    void *samples_buffer = (*env)->GetDirectBufferAddress(env, samples);
    size_t samples_capacity = (*env)->GetDirectBufferCapacity(env, samples);
    void *dict_buff = (*env)->GetDirectBufferAddress(env, dictBuffer);
    size_t dict_capacity = (*env)->GetDirectBufferCapacity(env, dictBuffer);
    if (samples_buffer == NULL || dict_buff == NULL || dict_capacity < 0) {
        goto E1;
    }

    /* convert sized from int to size_t */
    jsize num_samples = (*env)->GetArrayLength(env, sampleSizes);
    size_t *samples_sizes = malloc(sizeof(size_t) * num_samples);
    if (!samples_sizes) {
        jclass eClass = (*env)->FindClass(env, "java/lang/OutOfMemoryError");
        (*env)->ThrowNew(env, eClass, "native heap");
        goto E1;
    }
    jint *sample_sizes_array = (*env)->GetPrimitiveArrayCritical(env, sampleSizes, NULL);
    if (sample_sizes_array == NULL) goto E2;
    size_t total_samples_size = 0;
    for (int i = 0; i < num_samples; i++) {
        if (sample_sizes_array[i] < 0) {
            (*env)->ReleasePrimitiveArrayCritical(env, sampleSizes, sample_sizes_array, JNI_ABORT);
            goto E2;
        }
        total_samples_size += (size_t) sample_sizes_array[i];
        samples_sizes[i] = sample_sizes_array[i];
    }
    (*env)->ReleasePrimitiveArrayCritical(env, sampleSizes, sample_sizes_array, JNI_ABORT);
    if (total_samples_size > samples_capacity) goto E2;

    if (legacy == JNI_TRUE) {
        ZDICT_legacy_params_t params;
        memset(&params, 0, sizeof(params));
        params.zParams.compressionLevel = compressionLevel;
        size = ZDICT_trainFromBuffer_legacy(dict_buff, dict_capacity, samples_buffer, samples_sizes, num_samples, params);
    } else {
        size = trainFromBuffer_level(dict_buff, dict_capacity, samples_buffer, samples_sizes, num_samples, compressionLevel);
    }
E2: free(samples_sizes);
E1: return size;
}

