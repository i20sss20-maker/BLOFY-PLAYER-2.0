// Isolated JNI integration candidate. Not packaged in the shipping APK.
#include <jni.h>
#include <mpv/client.h>
#include <cstdint>
#include <cstring>
#include <mutex>
#include <string>

extern "C" {
#include <libavcodec/jni.h>
}

namespace {
std::mutex guard;
mpv_handle* handle = nullptr;
jobject surface = nullptr;
jobject app_context = nullptr;

bool option(const char* key, const char* value) {
    return mpv_set_option_string(handle, key, value) >= 0;
}

void cleanup(JNIEnv* env) {
    if (handle) {
        mpv_terminate_destroy(handle);
        handle = nullptr;
    }
    // The decoder and VO must be destroyed before releasing the Java references.
    if (surface) { env->DeleteGlobalRef(surface); surface = nullptr; }
    if (app_context) {
        av_jni_set_android_app_ctx(nullptr, nullptr);
        env->DeleteGlobalRef(app_context);
        app_context = nullptr;
    }
}

bool loopback(const std::string& url) {
    // Match the exact random path produced by SecureVodEngineRelay.
    const std::string prefix = "http://127.0.0.1:";
    if (url.compare(0, prefix.size(), prefix) != 0) return false;
    size_t slash = url.find('/', prefix.size());
    if (slash == std::string::npos || slash == prefix.size() ||
        slash - prefix.size() > 5) return false;
    unsigned port = 0;
    for (size_t i = prefix.size(); i < slash; ++i) {
        char c = url[i];
        if (c < '0' || c > '9') return false;
        port = port * 10 + unsigned(c - '0');
    }
    if (port == 0 || port > 65535) return false;
    const auto route = url.substr(slash + 1);
    if (route.size() != 78 || route.substr(72) != "/video") return false;
    for (size_t i = 0; i < 72; ++i) {
        const char c = route[i];
        const size_t p = i % 36;
        if (p == 8 || p == 13 || p == 18 || p == 23) {
            if (c != '-') return false;
        } else if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f'))) return false;
    }
    return true;
}
} // namespace

extern "C" JNIEXPORT jint JNICALL
Java_tv_blofy_player_core_playback_MpvNativeBridge_nativeOpen(
    JNIEnv* env, jobject, jobject context, jobject target, jstring source,
    jboolean hardware) {
    std::lock_guard<std::mutex> lock(guard);
    if (handle || !context || !target || !source) return -1;
    const char* raw = env->GetStringUTFChars(source, nullptr);
    if (!raw) return -1;
    std::string url(raw);
    env->ReleaseStringUTFChars(source, raw);
    if (!loopback(url)) return -2;
    JavaVM* vm = nullptr;
    if (env->GetJavaVM(&vm) != JNI_OK || !vm || av_jni_set_java_vm(vm, nullptr) < 0)
        return -3;
    app_context = env->NewGlobalRef(context);
    surface = env->NewGlobalRef(target);
    if (!app_context || !surface) { cleanup(env); return -4; }
    if (av_jni_set_android_app_ctx(app_context, nullptr) < 0) {
        cleanup(env); return -4;
    }
    handle = mpv_create();
    if (!handle) { cleanup(env); return -5; }
    // No user scripts, external config or broad network protocols.
    if (!option("config", "no") || !option("load-scripts", "no") ||
        !option("terminal", "no") || !option("ytdl", "no") ||
        !option("input-default-bindings", "no") ||
        !option("vo", "gpu") || !option("gpu-context", "android") ||
        !option("hwdec", hardware ? "mediacodec-copy" : "no") ||
        !option("demuxer-lavf-o", "protocol_whitelist=http,tcp") ||
        !option("idle", "yes")) { cleanup(env); return -6; }
    int64_t wid = reinterpret_cast<intptr_t>(surface);
    if (mpv_set_option(handle, "wid", MPV_FORMAT_INT64, &wid) < 0 ||
        mpv_initialize(handle) < 0) { cleanup(env); return -7; }
    const char* args[] = {"loadfile", url.c_str(), "replace", nullptr};
    if (mpv_command(handle, args) < 0) { cleanup(env); return -8; }
    return 0;
}

extern "C" JNIEXPORT jint JNICALL
Java_tv_blofy_player_core_playback_MpvNativeBridge_nativePause(
    JNIEnv*, jobject, jboolean paused) {
    std::lock_guard<std::mutex> lock(guard);
    if (!handle) return -1;
    int value = paused ? 1 : 0;
    return mpv_set_property(handle, "pause", MPV_FORMAT_FLAG, &value);
}

extern "C" JNIEXPORT jint JNICALL
Java_tv_blofy_player_core_playback_MpvNativeBridge_nativeSeek(
    JNIEnv*, jobject, jlong position) {
    std::lock_guard<std::mutex> lock(guard);
    if (!handle || position < 0) return -1;
    double seconds = static_cast<double>(position) / 1000.0;
    return mpv_set_property(handle, "time-pos", MPV_FORMAT_DOUBLE, &seconds);
}

extern "C" JNIEXPORT jlong JNICALL
Java_tv_blofy_player_core_playback_MpvNativeBridge_nativePosition(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lock(guard);
    double seconds = 0;
    if (!handle || mpv_get_property(handle, "time-pos", MPV_FORMAT_DOUBLE, &seconds) < 0)
        return -1;
    if (!(seconds >= 0 && seconds < 8640000)) return -1;
    return static_cast<jlong>(seconds * 1000.0);
}

// Nonblocking event polling, called by the single owner thread. Do not forward
// raw mpv error/log text, which can contain request URLs.
extern "C" JNIEXPORT jint JNICALL
Java_tv_blofy_player_core_playback_MpvNativeBridge_nativeEvent(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lock(guard);
    if (!handle) return -1;
    mpv_event* event = mpv_wait_event(handle, 0);
    if (!event) return 0;
    if (event->event_id == MPV_EVENT_FILE_LOADED) return 1;
    if (event->event_id == MPV_EVENT_END_FILE) {
        const auto* end = static_cast<mpv_event_end_file*>(event->data);
        if (end && end->reason == MPV_END_FILE_REASON_ERROR) return -2;
        if (end && end->reason == MPV_END_FILE_REASON_EOF) return 2;
        return 0;
    }
    if (event->event_id == MPV_EVENT_SHUTDOWN) return -3;
    return 0;
}

extern "C" JNIEXPORT void JNICALL
Java_tv_blofy_player_core_playback_MpvNativeBridge_nativeClose(JNIEnv* env, jobject) {
    std::lock_guard<std::mutex> lock(guard);
    cleanup(env);
}
