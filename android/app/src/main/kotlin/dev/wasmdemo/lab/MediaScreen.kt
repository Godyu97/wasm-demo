package dev.wasmdemo.lab

import android.content.Intent
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable
fun MediaScreen(video: Boolean, model: MediaModel = viewModel()) {
    val context = LocalContext.current
    val state by model.ui.collectAsStateWithLifecycle()
    val enabled = state.busy == null
    val mime = if (video) "video/mp4" else "image/jpeg"
    val picker =
        rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
            uri?.let { model.select(it, video) }
        }
    val save =
        rememberLauncherForActivityResult(CreateDocument(mime)) { uri ->
            uri?.let(model::save)
        }

    var limit by rememberSaveable { mutableIntStateOf(if (video) 720 else 0) }
    var audio by rememberSaveable { mutableStateOf(true) }
    val source = state.original
    val result = state.result
    val sourceKbps = source?.bitrateKbps ?: 0
    val suggested = suggestedKbps(sourceKbps, audio)
    var manualKbps by rememberSaveable(source?.file?.path) { mutableIntStateOf(0) }
    var jpegQuality by rememberSaveable { mutableIntStateOf(80) }
    val quality = if (video) manualKbps.takeIf { it > 0 } ?: suggested else jpegQuality
    val maxKbps = if (sourceKbps > 0) sourceKbps.coerceIn(512, 12000) else 12000
    Column(
        Modifier.fillMaxWidth()
            .wrapContentWidth()
            .widthIn(max = 680.dp)
            .verticalScroll(rememberScrollState())
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(15.dp),
    ) {
        if (source == null) {
            val item = if (video) Experiment.VIDEO else Experiment.PHOTO
            Surface(shape = RoundedCornerShape(18.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Art(item, Modifier.size(110.dp))
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            if (video) "H.264  /  MP4" else "JPEG · PNG · WebP",
                            fontWeight = FontWeight.Bold,
                        )
                        Text(if (video) "使用设备编码器处理" else "最多 3200 万像素 · 64 MiB", fontSize = 13.sp)
                        Text("仅在本机处理", fontSize = 13.sp)
                    }
                }
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Preview("原始", source, Modifier.weight(1f))
                if (result != null) Preview("压缩后", result, Modifier.weight(1f))
            }
            if (result != null) {
                Text(
                    savings(source.bytes, result.bytes),
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Black,
                    color =
                        if (result.bytes > source.bytes) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.primary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button({ save.launch(result.file.name) }, Modifier.weight(1f), enabled) {
                        Text("保存到…")
                    }
                    OutlinedButton(
                        {
                            try {
                                val uri =
                                    FileProvider.getUriForFile(
                                        context,
                                        context.packageName + ".exports",
                                        result.file,
                                    )
                                val intent =
                                    Intent(Intent.ACTION_SEND)
                                        .setType(mime)
                                        .putExtra(Intent.EXTRA_STREAM, uri)
                                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                context.startActivity(Intent.createChooser(intent, "分享压缩结果"))
                            } catch (_: Exception) {
                                model.message("无法分享，请重新压缩或保存到本地")
                            }
                        },
                        Modifier.weight(1f),
                        enabled,
                    ) {
                        Text("分享")
                    }
                }
            }
        }
        OutlinedButton(
            {
                picker.launch(
                    PickVisualMediaRequest(
                        if (video) PickVisualMedia.VideoOnly else PickVisualMedia.ImageOnly
                    )
                )
            },
            Modifier.fillMaxWidth(),
            enabled,
        ) {
            Text(if (source != null) "重新选择" else if (video) "选择视频" else "选择图片")
        }
        Text(
            if (video) "视频码率    $quality kbps" + (if (manualKbps == 0) " · 自动" else "")
            else "JPEG 质量    $quality%",
            fontWeight = FontWeight.Bold,
        )
        Slider(
            quality.toFloat(),
            {
                if (video) manualKbps = it.toInt() else jpegQuality = kotlin.math.round(it).toInt()
                model.invalidateResult()
            },
            enabled = enabled,
            valueRange = if (video) 96f..maxKbps.toFloat() else 1f..100f,
        )
        if (video && manualKbps > 0) {
            TextButton(
                {
                    manualKbps = 0
                    model.invalidateResult()
                },
                enabled = enabled,
            ) {
                Text("恢复自动码率 · $suggested kbps")
            }
        }
        Text(if (video) "最大高度" else "最大宽度", fontWeight = FontWeight.Bold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val values =
                if (video) listOf(240, 480, 720, 1080, 2160) else listOf(0, 640, 1280, 1920, 2560)
            values.forEach { value ->
                FilterChip(
                    limit == value,
                    {
                        limit = value
                        model.invalidateResult()
                    },
                    { Text(if (value == 0) "原尺寸" else value.toString()) },
                    enabled = enabled,
                )
            }
        }
        if (video) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("保留音频", Modifier.weight(1f))
                Switch(
                    audio,
                    {
                        audio = it
                        model.invalidateResult()
                    },
                    enabled = enabled,
                )
            }
        }
        state.message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        if (!enabled) {
            state.percent?.let { LinearProgressIndicator({ it / 100f }, Modifier.fillMaxWidth()) }
                ?: LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        if (video && state.busy == "正在压缩") {
            OutlinedButton({ model.cancel() }, Modifier.fillMaxWidth()) {
                Text("取消压缩  ${state.percent?.let { "$it%" }.orEmpty()}")
            }
        } else {
            Button(
                { model.compress(video, quality, limit, audio) },
                Modifier.fillMaxWidth().height(52.dp),
                enabled && source != null,
            ) {
                Text(state.busy ?: "开始压缩")
            }
        }
    }
}

@Composable
private fun Preview(title: String, media: Media, modifier: Modifier) {
    Surface(modifier, shape = RoundedCornerShape(15.dp)) {
        Column(Modifier.padding(10.dp)) {
            Text(title, fontWeight = FontWeight.Bold)
            media.preview?.let {
                Image(it.asImageBitmap(), title, Modifier.fillMaxWidth().height(138.dp))
            }
            Text(Formatter.formatFileSize(LocalContext.current, media.bytes), fontSize = 18.sp)
            Text("${media.width} × ${media.height}", fontSize = 13.sp)
        }
    }
}
