// Based on code from https://github.com/WalkerKnapp/devolay (Apache 2.0).

#include "ndi-wrapper.h"

#include <android/log.h>
#include <cstdarg>
#include <cstdlib>
#include <dlfcn.h>

// FFmpeg, which libndi uses for NDI HX, logs to stderr, which Android discards. Route it to logcat.
static void ffmpegLog(void *, int level, const char *format, va_list args) {
    if (level > 32) { // AV_LOG_INFO
        return;
    }
    int priority = level <= 16 ? ANDROID_LOG_ERROR : level <= 24 ? ANDROID_LOG_WARN : ANDROID_LOG_INFO;
    __android_log_vprint(priority, "FFmpeg", format, args);
}

static void routeFfmpegLog() {
    void *avutil = dlopen("libavutil-ndi.so.59", RTLD_NOW | RTLD_NOLOAD);
    if (avutil == nullptr) {
        return;
    }
    auto setCallback = reinterpret_cast<void (*)(void (*)(void *, int, const char *, va_list))>(
            dlsym(avutil, "av_log_set_callback"));
    auto setLevel = reinterpret_cast<void (*)(int)>(dlsym(avutil, "av_log_set_level"));
    if (setCallback != nullptr && setLevel != nullptr) {
        setLevel(32);
        setCallback(ffmpegLog);
    }
}

extern "C" {
    // Helper: Convert std::string to jstring
    jstring stringToJString(JNIEnv* env, const std::string& str) {
        return env->NewStringUTF(str.c_str());
    }

    jboolean boolToJBoolean(bool value) {
        return value ? JNI_TRUE : JNI_FALSE;
    }

    JNIEXPORT jboolean JNICALL
    Java_de_daubli_feedwatch_ndi_Ndi_nInitializeNDI(JNIEnv *env, jobject thiz, jstring jConfigDir, jstring jTmpDir) {
        // the library reads these when it first needs them, not when it is loaded
        if (jConfigDir != nullptr) {
            const char *configDir = env->GetStringUTFChars(jConfigDir, nullptr);
            setenv("NDI_CONFIG_DIR", configDir, 1);
            env->ReleaseStringUTFChars(jConfigDir, configDir);
        }
        if (jTmpDir != nullptr) {
            const char *tmpDir = env->GetStringUTFChars(jTmpDir, nullptr);
            setenv("TMPDIR", tmpDir, 1);
            env->ReleaseStringUTFChars(jTmpDir, tmpDir);
        }
        routeFfmpegLog();
        return boolToJBoolean(NDIlib_initialize());
    }

    JNIEXPORT jstring JNICALL
    Java_de_daubli_feedwatch_ndi_Ndi_nGetNdiVersion(JNIEnv* env, jobject thiz) {
        const char* version = NDIlib_version();
        if (version == nullptr) {
            version = "Unknown";
        }
        return stringToJString(env, version);
    }

    JNIEXPORT jboolean JNICALL
    Java_de_daubli_feedwatch_ndi_Ndi_nIsSupportedCpu(JNIEnv *env, jclass jClazz) {
        return boolToJBoolean(NDIlib_is_supported_CPU());
    }
}
