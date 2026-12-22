package dev.wasmdemo.lab

import android.app.ActivityManager
import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.wasmdemo.nativecore.LabException
import dev.wasmdemo.nativecore.compressFile
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class Media(
    val file: File,
    val bytes: Long,
    val width: Int,
    val height: Int,
    val preview: Bitmap?,
    val bitrateKbps: Int = 0,
)

data class MediaState(
    val original: Media? = null,
    val result: Media? = null,
    val busy: String? = null,
    val percent: Int? = null,
    val message: String? = null,
)

fun savings(before: Long, after: Long): String {
    if (before <= 0) return "大小未知"
    val percent = (1.0 - after.toDouble() / before) * 100
    return String.format(
        Locale.ROOT,
        if (percent >= 0) "节省 %.1f%%" else "增大 %.1f%%",
        kotlin.math.abs(percent),
    )
}

// Reserve room for AAC audio and MP4 overhead within the source bitrate.
internal fun suggestedKbps(totalKbps: Int, audio: Boolean): Int {
    if (totalKbps <= 0) return 3000
    return ((totalKbps * 0.60).toInt() - if (audio) 64 else 0).coerceIn(96, 3000)
}

internal fun copyLimited(
    source: InputStream,
    output: OutputStream,
    limit: Long,
    checkActive: () -> Unit = {},
) {
    val buffer = ByteArray(64 * 1024)
    var count = 0L
    while (true) {
        checkActive()
        val size = source.read(buffer)
        if (size < 0) break
        count += size
        require(count <= limit) { "图片文件超过 64 MiB，请选择较小的图片" }
        output.write(buffer, 0, size)
    }
    require(count > 0) { "文件为空" }
}

internal fun inspect(file: File, video: Boolean): Media {
    if (video) {
        val reader = MediaMetadataRetriever()
        try {
            reader.setDataSource(file.path)
            fun value(key: Int) = reader.extractMetadata(key)?.toIntOrNull() ?: 0
            val rotated = value(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) % 180 != 0
            val w = value(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
            val h = value(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            require(w > 0 && h > 0) { "无法识别视频轨道" }
            val preview =
                if (Build.VERSION.SDK_INT >= 27)
                    reader.getScaledFrameAtTime(
                        0,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                        512,
                        512,
                    )
                else null
            val duration = value(MediaMetadataRetriever.METADATA_KEY_DURATION)
            val kbps =
                if (duration > 0) (file.length() * 8 / duration).toInt()
                else value(MediaMetadataRetriever.METADATA_KEY_BITRATE) / 1000
            return Media(
                file,
                file.length(),
                if (rotated) h else w,
                if (rotated) w else h,
                preview,
                kbps,
            )
        } finally {
            reader.release()
        }
    }
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, options)
    val w = options.outWidth
    val h = options.outHeight
    require(
        options.outMimeType in listOf("image/jpeg", "image/png", "image/webp") && w > 0 && h > 0
    ) {
        "请使用有效的 PNG、JPEG 或 WebP 图片"
    }
    require(w.toLong() * h <= 32_000_000L) { "图片超过 3200 万像素，请选择较小的图片" }
    options.inJustDecodeBounds = false
    options.inSampleSize = 1
    while (maxOf(w, h) / options.inSampleSize > 768) options.inSampleSize *= 2
    val preview = requireNotNull(BitmapFactory.decodeFile(file.path, options)) { "图片解码失败" }
    return Media(file, file.length(), w, h, preview)
}

class MediaModel(private val app: Application) : AndroidViewModel(app) {
    private val state = MutableStateFlow(MediaState())
    val ui = state.asStateFlow()
    private var task: Job? = null

    fun message(text: String) = state.update { it.copy(message = text) }

    fun invalidateResult() = state.update { it.copy(result = null, message = null) }

    fun cancel() = task?.cancel()

    private fun runTask(label: String, block: suspend () -> Unit) {
        if (state.value.busy != null) return
        state.update { it.copy(busy = label, message = null) }
        task = viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                message("已取消")
                throw e
            } catch (e: LabException.Image) {
                message(e.reason)
            } catch (_: OutOfMemoryError) {
                message("内存不足，请选择较小的文件")
            } catch (_: LinkageError) {
                message("无法加载 Rust 模块，请检查应用安装")
            } catch (e: IllegalArgumentException) {
                message(e.message ?: "文件格式不受支持")
            } catch (_: Exception) {
                message("处理失败，请检查文件、设备编码支持和剩余空间")
            } finally {
                state.update { it.copy(busy = null, percent = null) }
            }
        }
    }

    fun select(uri: Uri, video: Boolean) =
        runTask("正在读取文件") {
            val old = state.value.original
            withContext(Dispatchers.IO) {
                app.cacheDir
                    .listFiles()
                    ?.filter {
                        it.name.startsWith("source-") &&
                            it != old?.file &&
                            it.lastModified() < System.currentTimeMillis() - 86_400_000
                    }
                    ?.forEach { it.delete() }
                val file =
                    File.createTempFile("source-", if (video) ".video" else ".image", app.cacheDir)
                try {
                    checkNotNull(app.contentResolver.openInputStream(uri)).use { source ->
                        file.outputStream().use { output ->
                            val job = coroutineContext.job
                            copyLimited(source, output, if (video) Long.MAX_VALUE else 64L shl 20) {
                                job.ensureActive()
                            }
                        }
                    }
                    val media = inspect(file, video)
                    ensureActive()
                    state.update { it.copy(original = media, result = null) }
                    old?.file?.delete()
                } finally {
                    if (state.value.original?.file != file) file.delete()
                }
            }
        }

    fun compress(video: Boolean, quality: Int, limit: Int, audio: Boolean) {
        val source = state.value.original ?: return
        runTask("正在压缩") {
            val target =
                withContext(Dispatchers.IO) {
                    val dir = File(app.cacheDir, "exports").apply { mkdirs() }
                    dir.listFiles()
                        ?.filter { it.lastModified() < System.currentTimeMillis() - 86_400_000 }
                        ?.forEach { it.delete() }
                    File.createTempFile("arcade-", if (video) ".mp4" else ".jpg", dir)
                }
            try {
                if (video) {
                    exportVideo(app, source, target, limit, quality, audio) { progress ->
                        state.update { it.copy(percent = progress) }
                    }
                } else {
                    withContext(Dispatchers.Default) {
                        // Rust allocations are outside the JVM heap. Leave Android's low-memory
                        // reserve intact even when Triangle needs a floating-point resize buffer.
                        val info = ActivityManager.MemoryInfo()
                        app.getSystemService(ActivityManager::class.java).getMemoryInfo(info)
                        val pixels = source.width.toLong() * source.height
                        val scaled = limit in 1 until source.width
                        val required = source.bytes + pixels * (if (scaled) 28 else 12)
                        require(!info.lowMemory && required < info.availMem - info.threshold) {
                            "设备可用内存不足，请关闭其他应用或选择较小的图片"
                        }
                        compressFile(
                            source.file.path,
                            target.path,
                            quality.toUByte(),
                            limit.toUInt(),
                        )
                    }
                }
                val result = withContext(Dispatchers.IO) { inspect(target, video) }
                state.update { it.copy(result = result) }
            } finally {
                if (state.value.result?.file != target) target.delete()
            }
        }
    }

    fun save(uri: Uri) {
        val result = state.value.result ?: return
        runTask("正在保存") {
            withContext(Dispatchers.IO) {
                checkNotNull(app.contentResolver.openOutputStream(uri, "wt")).use { destination ->
                    result.file.inputStream().use { it.copyTo(destination) }
                }
            }
            message("已保存")
        }
    }

    override fun onCleared() {
        state.value.original?.file?.delete()
    }
}
