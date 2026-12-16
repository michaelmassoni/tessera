package io.github.michaelmassoni.tessera.music.audio

import android.content.Context
import android.media.MediaFormat
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.Metadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.extractor.metadata.id3.InternalFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import io.github.michaelmassoni.tessera.music.engine.ReplayGain

/**
 * ExoPlayer's renderers with ReplayGain added: [replayGain] in the audio sink, and an audio
 * renderer that hands it each song's tags.
 */
@UnstableApi
class MusicRenderers(
    context: Context,
    private val replayGain: ReplayGainProcessor,
) : DefaultRenderersFactory(context) {
    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioOutputPlaybackParams: Boolean,
    ): AudioSink =
        DefaultAudioSink
            .Builder(context)
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParams)
            .setAudioProcessors(arrayOf(replayGain))
            .build()

    // Music uses no decoder extensions, so the platform's MediaCodec renderer is the only one.
    override fun buildAudioRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        audioSink: AudioSink,
        eventHandler: Handler,
        eventListener: AudioRendererEventListener,
        out: ArrayList<Renderer>,
    ) {
        out.add(
            TagReadingAudioRenderer(context, mediaCodecSelector, enableDecoderFallback, eventHandler, eventListener, audioSink, replayGain),
        )
    }
}

/**
 * Notes each song's ReplayGain tags as its audio is about to reach the sink: the format passed
 * here carries the file's metadata, and the sink is configured for the same queue item right after.
 */
@UnstableApi
private class TagReadingAudioRenderer(
    context: Context,
    mediaCodecSelector: MediaCodecSelector,
    enableDecoderFallback: Boolean,
    eventHandler: Handler,
    eventListener: AudioRendererEventListener,
    audioSink: AudioSink,
    private val replayGain: ReplayGainProcessor,
) : MediaCodecAudioRenderer(context, mediaCodecSelector, enableDecoderFallback, eventHandler, eventListener, audioSink) {
    override fun onOutputFormatChanged(
        format: Format,
        mediaFormat: MediaFormat?,
    ) {
        mediaPeriodId?.periodUid?.let { uid -> replayGain.noteTags(uid, ReplayGain.fromTags(tags(format.metadata))) }
        super.onOutputFormatChanged(format, mediaFormat)
    }
}

/** A file's text tags as (name, value): Vorbis comments, ID3 `TXXX` frames and iTunes `----` atoms. */
@OptIn(UnstableApi::class)
internal fun tags(metadata: Metadata?): List<Pair<String, String>> =
    (0 until (metadata?.length() ?: 0)).mapNotNull { i ->
        when (val entry = metadata!![i]) {
            is VorbisComment -> {
                entry.key to entry.value
            }

            is TextInformationFrame -> {
                entry.description?.takeIf { entry.id == "TXXX" }?.let { name ->
                    entry.values.firstOrNull()?.let {
                        name to
                            it
                    }
                }
            }

            is InternalFrame -> {
                entry.description to entry.text
            }

            else -> {
                null
            }
        }
    }
