#include "ndi-wrapper.h"
#include <cstring>

extern "C" {

JNIEXPORT jlong JNICALL
Java_de_daubli_feedwatch_ndi_NdiReceiver_receiveCreate(JNIEnv* env, jclass /*clazz*/, jint bandwidth, jstring jName)
{
    NDIlib_recv_create_v3_t recv_create_struct;
    std::memset(&recv_create_struct, 0, sizeof(recv_create_struct));
	recv_create_struct.color_format = NDIlib_recv_color_format_UYVY_BGRA;

    recv_create_struct.bandwidth = static_cast<NDIlib_recv_bandwidth_e>(bandwidth);

    recv_create_struct.allow_video_fields = true;
    recv_create_struct.source_to_connect_to = nullptr;

    // null lets the library name it after the app and the receiver's number
    const char* name = (jName != nullptr) ? env->GetStringUTFChars(jName, nullptr) : nullptr;
    recv_create_struct.p_ndi_recv_name = name;

    NDIlib_recv_instance_t receiver = NDIlib_recv_create_v3(&recv_create_struct);

    if (jName != nullptr) env->ReleaseStringUTFChars(jName, name);

    return reinterpret_cast<jlong>(receiver);
}

/**
 * Connect by value (name/url). To disconnect, pass (null, null).
 */
JNIEXPORT void JNICALL
Java_de_daubli_feedwatch_ndi_NdiReceiver_receiveConnect(
    JNIEnv* env, jclass /*clazz*/, jlong pReceiver, jstring jName, jstring jUrlAddress)
{
    auto recv = reinterpret_cast<NDIlib_recv_instance_t>(pReceiver);
    if (!recv) {
        env->ThrowNew(env->FindClass("java/lang/RuntimeException"),
                      "NDI receiver instance pointer is null in native code!");
        return;
    }

    // Disconnect if both null (or caller wants to clear connection)
    if (jName == nullptr && jUrlAddress == nullptr) {
        NDIlib_recv_connect(recv, nullptr);
        return;
    }

    const char* name = (jName != nullptr) ? env->GetStringUTFChars(jName, nullptr) : nullptr;
    const char* url  = (jUrlAddress != nullptr) ? env->GetStringUTFChars(jUrlAddress, nullptr) : nullptr;

    NDIlib_source_t src;
    std::memset(&src, 0, sizeof(src));
    src.p_ndi_name = name;
    // a source known only by its name, e.g. from a controller, is looked up by the library
    src.p_url_address = (url != nullptr && url[0] != '\0') ? url : nullptr;

    NDIlib_recv_connect(recv, &src);

    if (jName != nullptr) env->ReleaseStringUTFChars(jName, name);
    if (jUrlAddress != nullptr) env->ReleaseStringUTFChars(jUrlAddress, url);
}

/**
 * The name of the source the receiver is connected to now, also when a controller connected it through an NDI
 * Discovery Server, or null if it is not connected to one.
 */
JNIEXPORT jstring JNICALL
Java_de_daubli_feedwatch_ndi_NdiReceiver_receiveGetSourceName(JNIEnv* env, jclass /*clazz*/, jlong pReceiver)
{
    auto recv = reinterpret_cast<NDIlib_recv_instance_t>(pReceiver);
    if (!recv) return nullptr;

    // the name is returned whether it changed since the last call or not
    const char* name = nullptr;
    NDIlib_recv_get_source_name(recv, &name, 0);
    if (name == nullptr) return nullptr;

    jstring result = env->NewStringUTF(name);
    NDIlib_recv_free_string(recv, name);
    return result;
}

JNIEXPORT void JNICALL
Java_de_daubli_feedwatch_ndi_NdiReceiver_receiveDestroy(JNIEnv* env, jclass /*clazz*/, jlong pReceiver) {
    auto recv = reinterpret_cast<NDIlib_recv_instance_t>(pReceiver);
    if (!recv) return;
    NDIlib_recv_destroy(recv);
}

/**
 * Fills counts with the frames received since connecting: {video, dropped video, audio, dropped audio}.
 */
JNIEXPORT void JNICALL
Java_de_daubli_feedwatch_ndi_NdiReceiver_receiveGetPerformance(
    JNIEnv* env, jclass /*clazz*/, jlong pReceiver, jlongArray jCounts)
{
    auto recv = reinterpret_cast<NDIlib_recv_instance_t>(pReceiver);
    if (!recv) return;

    NDIlib_recv_performance_t total;
    NDIlib_recv_performance_t dropped;
    std::memset(&total, 0, sizeof(total));
    std::memset(&dropped, 0, sizeof(dropped));
    NDIlib_recv_get_performance(recv, &total, &dropped);

    jlong counts[4] = {total.video_frames, dropped.video_frames, total.audio_frames, dropped.audio_frames};
    env->SetLongArrayRegion(jCounts, 0, 4, counts);
}

JNIEXPORT jint JNICALL
Java_de_daubli_feedwatch_ndi_NdiReceiver_receiveGetConnectionCount(JNIEnv* env, jclass /*clazz*/, jlong pReceiver) {
    auto recv = reinterpret_cast<NDIlib_recv_instance_t>(pReceiver);
    if (!recv) return 0;
    return NDIlib_recv_get_no_connections(recv);
}

/**
 * Whether the connected source can be steered. It is only known a moment after connecting.
 */
JNIEXPORT jboolean JNICALL
Java_de_daubli_feedwatch_ndi_NdiReceiver_receivePtzIsSupported(JNIEnv* env, jclass /*clazz*/, jlong pReceiver)
{
    auto recv = reinterpret_cast<NDIlib_recv_instance_t>(pReceiver);
    return recv && NDIlib_recv_ptz_is_supported(recv) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_de_daubli_feedwatch_ndi_NdiReceiver_receivePtzPanTiltSpeed(
    JNIEnv* env, jclass /*clazz*/, jlong pReceiver, jfloat panSpeed, jfloat tiltSpeed)
{
    auto recv = reinterpret_cast<NDIlib_recv_instance_t>(pReceiver);
    if (recv) NDIlib_recv_ptz_pan_tilt_speed(recv, panSpeed, tiltSpeed);
}

JNIEXPORT void JNICALL
Java_de_daubli_feedwatch_ndi_NdiReceiver_receivePtzZoomSpeed(JNIEnv* env, jclass /*clazz*/, jlong pReceiver, jfloat speed)
{
    auto recv = reinterpret_cast<NDIlib_recv_instance_t>(pReceiver);
    if (recv) NDIlib_recv_ptz_zoom_speed(recv, speed);
}

JNIEXPORT void JNICALL
Java_de_daubli_feedwatch_ndi_NdiReceiver_receivePtzFocusSpeed(JNIEnv* env, jclass /*clazz*/, jlong pReceiver, jfloat speed)
{
    auto recv = reinterpret_cast<NDIlib_recv_instance_t>(pReceiver);
    if (recv) NDIlib_recv_ptz_focus_speed(recv, speed);
}

JNIEXPORT void JNICALL
Java_de_daubli_feedwatch_ndi_NdiReceiver_receivePtzAutoFocus(JNIEnv* env, jclass /*clazz*/, jlong pReceiver)
{
    auto recv = reinterpret_cast<NDIlib_recv_instance_t>(pReceiver);
    if (recv) NDIlib_recv_ptz_auto_focus(recv);
}

static bool attr_is_true(const char* xml, const char* attr) {
    if (!xml || !attr) return false;

    std::string s(xml);
    return s.find(std::string(attr) + "=\"true\"") != std::string::npos ||
           s.find(std::string(attr) + "='true'") != std::string::npos ||
           s.find(std::string(attr) + "=\"1\"") != std::string::npos ||
           s.find(std::string(attr) + "='1'") != std::string::npos;
}

JNIEXPORT jobject JNICALL
Java_de_daubli_feedwatch_ndi_NdiReceiver_receiveCaptureTally(
    JNIEnv* env,
    jclass,
    jlong pReceiver,
    jint timeoutMs
) {
    auto recv = reinterpret_cast<NDIlib_recv_instance_t>(pReceiver);
    if (!recv) return nullptr;

    NDIlib_metadata_frame_t metadataFrame;
    std::memset(&metadataFrame, 0, sizeof(metadataFrame));

    auto type = NDIlib_recv_capture_v3(
        recv,
        nullptr,
        nullptr,
        &metadataFrame,
        timeoutMs
    );

    if (type != NDIlib_frame_type_metadata || metadataFrame.p_data == nullptr) {
        return nullptr;
    }

    jobject result = nullptr;
    const char* xml = metadataFrame.p_data;

    if (std::strstr(xml, "<ndi_tally_echo") != nullptr) {
        bool onProgram = attr_is_true(xml, "on_program");
        bool onPreview = attr_is_true(xml, "on_preview");

        jclass tallyClass = env->FindClass("de/daubli/feedwatch/ndi/NdiTally");
        if (tallyClass != nullptr) {
            jmethodID ctor = env->GetMethodID(tallyClass, "<init>", "(ZZ)V");
            if (ctor != nullptr) {
                result = env->NewObject(
                    tallyClass,
                    ctor,
                    onProgram ? JNI_TRUE : JNI_FALSE,
                    onPreview ? JNI_TRUE : JNI_FALSE
                );
            }
        }
    }

    NDIlib_recv_free_metadata(recv, &metadataFrame);
    return result;
}

} // extern "C"
