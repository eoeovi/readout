// whisper.cpp JNI 封装
//
// 只暴露三个动作：初始化模型、识别一段 PCM、转写文本。
// 音频格式约定：16kHz 单声道 16bit PCM（whisper.cpp 要求 16kHz）
//
// 对应 Kotlin 侧：com.lj.nce.data.voice.whisper.WhisperNative

#include <jni.h>
#include <android/log.h>
#include <stdlib.h>
#include <string.h>
#include "whisper.h"

#define TAG "NceWhisper"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

/**
 * 初始化模型。返回 native context 指针，失败返回 0。
 * 模型文件不存在或格式不对时返回 0，不崩溃。
 */
JNIEXPORT jlong JNICALL
Java_com_lj_nce_data_voice_whisper_WhisperNative_nativeInit(
        JNIEnv *env, jobject thiz, jstring modelPath) {
    (void) thiz;
    const char *path = (*env)->GetStringUTFChars(env, modelPath, NULL);
    if (path == NULL) return 0;

    struct whisper_context_params cparams = whisper_context_default_params();
    // 单线程更省电也更稳；用默认的 CPU 后端
    struct whisper_context *ctx = whisper_init_from_file_with_params(path, cparams);
    (*env)->ReleaseStringUTFChars(env, modelPath, path);

    if (ctx == NULL) {
        LOGE("模型加载失败");
        return 0;
    }
    LOGI("模型加载成功");
    return (jlong) ctx;
}

JNIEXPORT void JNICALL
Java_com_lj_nce_data_voice_whisper_WhisperNative_nativeFree(
        JNIEnv *env, jobject thiz, jlong ctxPtr) {
    (void) env; (void) thiz;
    struct whisper_context *ctx = (struct whisper_context *) ctxPtr;
    if (ctx != NULL) {
        whisper_free(ctx);
    }
}

/**
 * 识别一段 16kHz 单声道 16bit PCM。
 * 返回转写文本（JNI 分配的字符串，调用方需 DeleteStringUTFChars 或由 JVM 接管）。
 * hotwords 用逗号分隔，作为 initial_prompt 注入本课生词提升专名识别。
 */
JNIEXPORT jstring JNICALL
Java_com_lj_nce_data_voice_whisper_WhisperNative_nativeTranscribe(
        JNIEnv *env, jobject thiz,
        jlong ctxPtr,
        jbyteArray pcmData,
        jstring hotwords) {
    (void) thiz;
    struct whisper_context *ctx = (struct whisper_context *) ctxPtr;
    if (ctx == NULL) return NULL;

    jsize len = (*env)->GetArrayLength(env, pcmData);
    if (len <= 0) return (*env)->NewStringUTF(env, "");

    jbyte *bytes = (*env)->GetByteArrayElements(env, pcmData, NULL);
    if (bytes == NULL) return NULL;

    // 16bit PCM → float
    int n_samples = len / 2;
    float *samples = (float *) malloc(sizeof(float) * n_samples);
    if (samples == NULL) {
        (*env)->ReleaseByteArrayElements(env, pcmData, bytes, JNI_ABORT);
        return NULL;
    }
    int16_t *pcm = (int16_t *) bytes;
    for (int i = 0; i < n_samples; i++) {
        samples[i] = pcm[i] / 32768.0f;
    }
    (*env)->ReleaseByteArrayElements(env, pcmData, bytes, JNI_ABORT);

    struct whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.print_realtime = false;
    params.print_progress = false;
    params.print_timestamps = false;
    params.print_special = false;
    params.no_context = true;
    params.single_segment = false;
    params.language = "en";
    params.detect_language = false;

    // 热词注入：whisper.cpp 支持 initial_prompt
    const char *hw = hotwords ? (*env)->GetStringUTFChars(env, hotwords, NULL) : NULL;
    if (hw != NULL && strlen(hw) > 0) {
        params.initial_prompt = hw;
    }

    int rc = whisper_full(ctx, params, samples, n_samples);
    if (rc != 0) {
        LOGE("识别失败 rc=%d", rc);
        free(samples);
        if (hw) (*env)->ReleaseStringUTFChars(env, hotwords, hw);
        return (*env)->NewStringUTF(env, "");
    }

    int n_segments = whisper_full_n_segments(ctx);
    // 收集所有 segment 文本
    size_t total = 1;
    for (int i = 0; i < n_segments; i++) {
        const char *t = whisper_full_get_segment_text(ctx, i);
        if (t) total += strlen(t);
    }
    char *out = (char *) malloc(total);
    out[0] = '\0';
    for (int i = 0; i < n_segments; i++) {
        const char *t = whisper_full_get_segment_text(ctx, i);
        if (t) strcat(out, t);
    }

    free(samples);
    if (hw) (*env)->ReleaseStringUTFChars(env, hotwords, hw);

    jstring result = (*env)->NewStringUTF(env, out);
    free(out);
    return result;
}
