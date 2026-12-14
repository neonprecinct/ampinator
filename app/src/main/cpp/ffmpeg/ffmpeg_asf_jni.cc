// SPDX-License-Identifier: GPL-3.0-or-later

#include <android/log.h>
#include <jni.h>
#include <stdio.h>
#include <stdlib.h>

#include "ffmpeg_asf.h"

static WmaAsf *as_handle(jlong handle) { return (WmaAsf *)(intptr_t)handle; }

extern "C" JNIEXPORT jlong JNICALL
Java_com_phosphor_player_playback_WmaNative_nativeOpen(JNIEnv *env, jobject, jbyteArray data) {
    if (!data) return 0;
    jsize size = env->GetArrayLength(data);
    if (size <= 0) return 0;
    jbyte *bytes = env->GetByteArrayElements(data, NULL);
    if (!bytes) return 0;
    WmaAsf *w = wma_asf_open((const uint8_t *)bytes, size);
    env->ReleaseByteArrayElements(data, bytes, JNI_ABORT);
    if (!w) {
        __android_log_print(ANDROID_LOG_ERROR, "PhosphorWma", "asf open failed bytes=%d %s",
                            (int)size, wma_asf_last_error());
        return 0;
    }
    int extra_size = 0;
    const uint8_t *extra = wma_asf_extra(w, &extra_size);
    char hex[80] = "";
    int hex_n = extra_size < 24 ? extra_size : 24;
    int pos = 0;
    for (int i = 0; i < hex_n && pos < (int)sizeof(hex) - 3; i++) {
        pos += snprintf(hex + pos, sizeof(hex) - (size_t)pos, "%02x", extra[i]);
    }
    if (extra_size > hex_n && pos < (int)sizeof(hex) - 4) {
        snprintf(hex + pos, sizeof(hex) - (size_t)pos, "...");
    }
    __android_log_print(ANDROID_LOG_INFO, "PhosphorWma",
                        "asf open codec=%s rate=%d ch=%d align=%d bitrate=%lld extra=%d %s",
                        wma_asf_codec(w), wma_asf_sample_rate(w), wma_asf_channels(w),
                        wma_asf_block_align(w), (long long)wma_asf_bit_rate(w), extra_size,
                        extra_size > 0 ? hex : "-");
    return (jlong)(intptr_t)w;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_phosphor_player_playback_WmaNative_nativeLastError(JNIEnv *env, jobject) {
    return env->NewStringUTF(wma_asf_last_error());
}

extern "C" JNIEXPORT void JNICALL
Java_com_phosphor_player_playback_WmaNative_nativeClose(JNIEnv *, jobject, jlong handle) {
    wma_asf_close(as_handle(handle));
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_phosphor_player_playback_WmaNative_nativeCodec(JNIEnv *env, jobject, jlong handle) {
    return env->NewStringUTF(wma_asf_codec(as_handle(handle)));
}

extern "C" JNIEXPORT jint JNICALL
Java_com_phosphor_player_playback_WmaNative_nativeSampleRate(JNIEnv *, jobject, jlong handle) {
    return wma_asf_sample_rate(as_handle(handle));
}

extern "C" JNIEXPORT jint JNICALL
Java_com_phosphor_player_playback_WmaNative_nativeChannels(JNIEnv *, jobject, jlong handle) {
    return wma_asf_channels(as_handle(handle));
}

extern "C" JNIEXPORT jint JNICALL
Java_com_phosphor_player_playback_WmaNative_nativeBlockAlign(JNIEnv *, jobject, jlong handle) {
    return wma_asf_block_align(as_handle(handle));
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_phosphor_player_playback_WmaNative_nativeBitRate(JNIEnv *, jobject, jlong handle) {
    return wma_asf_bit_rate(as_handle(handle));
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_phosphor_player_playback_WmaNative_nativeExtradata(JNIEnv *env, jobject, jlong handle) {
    int size = 0;
    const uint8_t *extra = wma_asf_extra(as_handle(handle), &size);
    if (!extra || size <= 0) return env->NewByteArray(0);
    jbyteArray out = env->NewByteArray(size);
    if (!out) return NULL;
    env->SetByteArrayRegion(out, 0, size, (const jbyte *)extra);
    return out;
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_phosphor_player_playback_WmaNative_nativeDurationUs(JNIEnv *, jobject, jlong handle) {
    return wma_asf_duration_us(as_handle(handle));
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_phosphor_player_playback_WmaNative_nativeSeek(JNIEnv *, jobject, jlong handle, jlong time_us) {
    return wma_asf_seek(as_handle(handle), time_us) == 0 ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_phosphor_player_playback_WmaNative_nativeRead(JNIEnv *env, jobject, jlong handle) {
    uint8_t *data = NULL;
    int size = 0;
    int rc = wma_asf_read(as_handle(handle), &data, &size);
    if (rc <= 0 || !data || size <= 0) {
        free(data);
        return NULL;
    }
    jbyteArray out = env->NewByteArray(size);
    if (out) env->SetByteArrayRegion(out, 0, size, (const jbyte *)data);
    free(data);
    return out;
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_phosphor_player_playback_WmaNative_nativePtsUs(JNIEnv *, jobject, jlong handle) {
    return wma_asf_pts_us(as_handle(handle));
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_phosphor_player_playback_WmaNative_nativeIsKey(JNIEnv *, jobject, jlong handle) {
    return wma_asf_is_key(as_handle(handle)) ? JNI_TRUE : JNI_FALSE;
}
