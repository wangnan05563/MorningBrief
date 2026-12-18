package com.morningbrief.core.player

import android.content.Context
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import java.util.ArrayList

/** 将音量增强 PCM 处理器挂到默认 AudioSink 管线，不影响视频/字幕/扩展渲染器行为。 */
@OptIn(UnstableApi::class)
internal class VolumeBoostRenderersFactory(
    context: Context,
    private val volumeBoostAudioProcessor: VolumeBoostAudioProcessor,
) : DefaultRenderersFactory(context) {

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
        val enhancedSink = DefaultAudioSink.Builder(context)
            .setAudioProcessors(arrayOf(volumeBoostAudioProcessor))
            .build()
        super.buildAudioRenderers(
            context,
            extensionRendererMode,
            mediaCodecSelector,
            enableDecoderFallback,
            enhancedSink,
            eventHandler,
            eventListener,
            out,
        )
    }
}