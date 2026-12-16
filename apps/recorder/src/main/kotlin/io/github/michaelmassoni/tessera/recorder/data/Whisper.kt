package io.github.michaelmassoni.tessera.recorder.data

import io.github.michaelmassoni.tessera.recorder.engine.Segment
import io.github.michaelmassoni.tessera.recorder.engine.Transcript
import java.io.File

/**
 * whisper.cpp through JNI (`src/main/cpp/whisper_jni.cpp`). One instance holds one loaded model;
 * [close] frees it. Not thread-safe: one [transcribe] at a time, [cancel] and [progress] from any
 * thread.
 */
class Whisper private constructor(
    private var handle: Long,
) : AutoCloseable {
    /** Percent done of the piece being transcribed. */
    val progress: Int get() = if (handle != 0L) nativeProgress(handle) else 0

    /**
     * The speech in [samples] (16 kHz mono), with times from [offsetMs]; null if cancelled or it
     * failed. The text of earlier calls is context for this one.
     */
    fun transcribe(
        samples: FloatArray,
        offsetMs: Long,
        threads: Int,
    ): List<Segment>? {
        check(handle != 0L)
        val bytes = nativeTranscribe(handle, samples, threads) ?: return null
        return Transcript.decode(bytes.toString(Charsets.UTF_8)).segments.map {
            it.copy(startMs = it.startMs + offsetMs, endMs = it.endMs + offsetMs)
        }
    }

    fun cancel() {
        if (handle != 0L) nativeCancel(handle)
    }

    override fun close() {
        if (handle != 0L) nativeFree(handle)
        handle = 0
    }

    private external fun nativeTranscribe(
        handle: Long,
        samples: FloatArray,
        threads: Int,
    ): ByteArray?

    private external fun nativeProgress(handle: Long): Int

    private external fun nativeCancel(handle: Long)

    private external fun nativeFree(handle: Long)

    private external fun nativeLoad(model: String): Long

    companion object {
        /** Whether this phone has the native library (arm64 and x86_64 builds only). */
        val available: Boolean by lazy { runCatching { System.loadLibrary("tessera_whisper") }.isSuccess }

        /** Loads [model]; null if the library or the model won't load. */
        fun load(model: File): Whisper? {
            if (!available) return null
            val loader = Whisper(0)
            val handle = loader.nativeLoad(model.absolutePath)
            return if (handle == 0L) null else Whisper(handle)
        }
    }
}
