// The JNI side of Recorder's transcription (docs/recorder.md, "Transcription"); the Kotlin side is
// data/Whisper.kt. One Handle per loaded model. Progress and cancelling go through atomics that
// Kotlin polls and sets, so whisper's callbacks never call back into the JVM.

#include <android/log.h>
#include <jni.h>

#include <atomic>
#include <string>

#include "ggml-backend.h"
#include "whisper.h"

namespace {

constexpr const char *TAG = "TesseraWhisper";

struct Handle {
    whisper_context *ctx = nullptr;
    std::atomic<bool> cancel{false};
    std::atomic<int> progress{0};
};

void log_errors_only(ggml_log_level level, const char *text, void *) {
    if (level == GGML_LOG_LEVEL_ERROR) __android_log_write(ANDROID_LOG_ERROR, TAG, text);
}

#ifdef GGML_BACKEND_DL
// ggml's CPU backends for arm64, best first. Each says (ggml_backend_score) whether this CPU can
// run it, and ggml_backend_load refuses one that can't; the linker finds them inside the APK.
constexpr const char *CPU_BACKENDS[] = {
    "libggml-cpu-android_armv9.2_2.so", "libggml-cpu-android_armv9.2_1.so",
    "libggml-cpu-android_armv9.0_1.so", "libggml-cpu-android_armv8.6_1.so",
    "libggml-cpu-android_armv8.2_2.so", "libggml-cpu-android_armv8.2_1.so",
    "libggml-cpu-android_armv8.0_1.so",
};

bool load_cpu_backend() {
    static bool loaded = false;
    if (loaded) return true;
    for (const char *name : CPU_BACKENDS) {
        if (ggml_backend_load(name) != nullptr) {
            __android_log_print(ANDROID_LOG_INFO, TAG, "CPU backend: %s", name);
            loaded = true;
            return true;
        }
    }
    return false;
}
#else
bool load_cpu_backend() { return true; }
#endif

// Tabs and line breaks would break the transcript's line format (engine/Transcript.kt).
std::string one_line(const char *text) {
    std::string s(text != nullptr ? text : "");
    for (char &c : s) {
        if (c == '\t' || c == '\n' || c == '\r') c = ' ';
    }
    return s;
}

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_io_github_michaelmassoni_tessera_recorder_data_Whisper_nativeLoad(JNIEnv *env, jobject, jstring model) {
    whisper_log_set(log_errors_only, nullptr);
    ggml_log_set(log_errors_only, nullptr);
    if (!load_cpu_backend()) return 0;
    const char *path = env->GetStringUTFChars(model, nullptr);
    whisper_context_params params = whisper_context_default_params();
    params.use_gpu = false;
    whisper_context *ctx = whisper_init_from_file_with_params(path, params);
    env->ReleaseStringUTFChars(model, path);
    if (ctx == nullptr) return 0;
    auto *handle = new Handle();
    handle->ctx = ctx;
    return reinterpret_cast<jlong>(handle);
}

JNIEXPORT void JNICALL
Java_io_github_michaelmassoni_tessera_recorder_data_Whisper_nativeFree(JNIEnv *, jobject, jlong ptr) {
    auto *handle = reinterpret_cast<Handle *>(ptr);
    if (handle == nullptr) return;
    whisper_free(handle->ctx);
    delete handle;
}

JNIEXPORT void JNICALL
Java_io_github_michaelmassoni_tessera_recorder_data_Whisper_nativeCancel(JNIEnv *, jobject, jlong ptr) {
    reinterpret_cast<Handle *>(ptr)->cancel.store(true);
}

JNIEXPORT jint JNICALL
Java_io_github_michaelmassoni_tessera_recorder_data_Whisper_nativeProgress(JNIEnv *, jobject, jlong ptr) {
    return reinterpret_cast<Handle *>(ptr)->progress.load();
}

// Transcribes 16 kHz mono [samples]. Returns one line per segment, "startMs\tendMs\ttext", times
// relative to the start of [samples]; null if it failed or was cancelled. Whisper's state carries
// over from the previous call, so the text before is the context for this piece.
JNIEXPORT jbyteArray JNICALL
Java_io_github_michaelmassoni_tessera_recorder_data_Whisper_nativeTranscribe(
    JNIEnv *env, jobject, jlong ptr, jfloatArray samples, jint threads) {
    auto *handle = reinterpret_cast<Handle *>(ptr);
    handle->progress.store(0);

    whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.n_threads = threads;
    params.language = "en";
    params.translate = false;
    params.no_context = false;
    params.print_progress = false;
    params.print_realtime = false;
    params.print_special = false;
    params.print_timestamps = false;
    params.suppress_blank = true;
    params.progress_callback = [](whisper_context *, whisper_state *, int progress, void *data) {
        static_cast<Handle *>(data)->progress.store(progress);
    };
    params.progress_callback_user_data = handle;
    params.abort_callback = [](void *data) { return static_cast<Handle *>(data)->cancel.load(); };
    params.abort_callback_user_data = handle;

    jsize count = env->GetArrayLength(samples);
    jfloat *pcm = env->GetFloatArrayElements(samples, nullptr);
    int result = whisper_full(handle->ctx, params, pcm, count);
    env->ReleaseFloatArrayElements(samples, pcm, JNI_ABORT);
    if (result != 0 || handle->cancel.load()) return nullptr;

    std::string out;
    int segments = whisper_full_n_segments(handle->ctx);
    for (int i = 0; i < segments; i++) {
        // Whisper's times are in hundredths of a second.
        out += std::to_string(whisper_full_get_segment_t0(handle->ctx, i) * 10);
        out += '\t';
        out += std::to_string(whisper_full_get_segment_t1(handle->ctx, i) * 10);
        out += '\t';
        out += one_line(whisper_full_get_segment_text(handle->ctx, i));
        out += '\n';
    }
    handle->progress.store(100);
    // Bytes, not a jstring: a segment can end inside a UTF-8 character, which NewStringUTF rejects.
    jbyteArray bytes = env->NewByteArray(static_cast<jsize>(out.size()));
    env->SetByteArrayRegion(bytes, 0, static_cast<jsize>(out.size()), reinterpret_cast<const jbyte *>(out.data()));
    return bytes;
}

}  // extern "C"
