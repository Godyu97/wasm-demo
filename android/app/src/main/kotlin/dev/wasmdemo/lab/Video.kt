package dev.wasmdemo.lab

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.*
import java.io.File
import kotlinx.coroutines.*

@androidx.annotation.OptIn(UnstableApi::class)
internal suspend fun exportVideo(
    context: Context,
    source: Media,
    target: File,
    maxHeight: Int,
    bitrateKbps: Int,
    audio: Boolean,
    progress: (Int) -> Unit,
) =
    withContext(Dispatchers.Main.immediate) {
        val done = CompletableDeferred<Unit>()
        val settings = VideoEncoderSettings.Builder().setBitrate(bitrateKbps * 1000).build()
        val encoder =
            DefaultEncoderFactory.Builder(context)
                .setRequestedVideoEncoderSettings(settings)
                .setRequestedAudioEncoderSettings(
                    AudioEncoderSettings.Builder().setBitrate(64_000).build()
                )
                .build()
        val transformer =
            Transformer.Builder(context)
                // Avoid the default muxer reserving ~400 kB for the MP4 header on short clips.
                .setMuxerFactory(FrameworkMuxer.Factory())
                .setEncoderFactory(encoder)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .addListener(
                    object : Transformer.Listener {
                        override fun onCompleted(
                            composition: Composition,
                            exportResult: ExportResult,
                        ) {
                            done.complete(Unit)
                        }

                        override fun onError(
                            composition: Composition,
                            exportResult: ExportResult,
                            exportException: ExportException,
                        ) {
                            done.completeExceptionally(exportException)
                        }
                    }
                )
                .build()
        val media = MediaItem.fromUri(Uri.fromFile(source.file))
        val height = minOf(source.height, maxHeight)
        val item =
            EditedMediaItem.Builder(media)
                .setRemoveAudio(!audio)
                .setEffects(Effects(emptyList(), listOf(Presentation.createForHeight(height))))
                .build()
        val holder = ProgressHolder()
        try {
            transformer.start(item, target.path)
            while (!done.isCompleted) {
                if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                    progress(holder.progress)
                }
                delay(200)
            }
            done.await()
        } finally {
            if (!done.isCompleted) transformer.cancel()
        }
    }
