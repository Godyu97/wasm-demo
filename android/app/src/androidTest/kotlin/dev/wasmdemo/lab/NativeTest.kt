package dev.wasmdemo.lab

import android.media.MediaMetadataRetriever
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import dev.wasmdemo.nativecore.*
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class NativeTest {
    private val device = InstrumentationRegistry.getInstrumentation()
    private val context = device.targetContext
    private val assets = device.context.assets

    private fun fixture(name: String): File {
        val file = File(context.cacheDir, name)
        assets.open(name).use { input -> file.outputStream().use { input.copyTo(it) } }
        return file
    }

    @Test
    fun matchesWasmBytesAndReportsCorruption() {
        val result = File(context.cacheDir, "result.jpg")
        assets.open("jpeg.sha256").bufferedReader().useLines { lines ->
            lines.forEach { line ->
                val (hash, name) = line.split(' ')
                val input = fixture(name)
                compressFile(input.path, result.path, 80u, 48u)
                val meta = inspect(result, false)
                assertEquals(48, meta.width)
                assertEquals(32, meta.height)
                val digest = MessageDigest.getInstance("SHA-256").digest(result.readBytes())
                assertEquals(name, hash, digest.joinToString("") { "%02x".format(it) })
                input.delete()
            }
        }
        result.writeText("not an image")
        assertThrows(LabException.Image::class.java) {
            compressFile(result.path, result.path, 80u, 0u)
        }
        result.delete()
    }

    @Test
    fun nativeFrames() {
        Sandbox().use { world ->
            val before = world.frame(0f, false, -9.81f).floats()
            val after = world.frame(.03f, false, -9.81f).floats()
            assertEquals(36 * 7, after.size)
            assertTrue(after[246] < before[246])
        }
        Battle(80u).use { arena ->
            val first = arena.frame(.016f, 0f, 0f, 4u, 0f).floats()
            assertTrue(first[3] >= 9)
            assertEquals(4f, first[5], 0f)
        }
        Circuit(0u).use { race ->
            assertEquals(1536 * 7, race.road().floats().size)
            val start = System.nanoTime()
            var data = floatArrayOf()
            repeat(300) { data = race.frame(1.0 / 60, 4u, 0u, 0f).floats(data) }
            Log.i("RustArcade", "300 Moto calls + decoding in ${(System.nanoTime()-start)/1e6} ms")
            assertEquals(5f, data[0], .01f)
            assertTrue(data[17] > 10f && data.all { it.isFinite() })
        }
    }

    @Test
    fun largeImageIsSampledAndCompressed() {
        val source = File(context.cacheDir, "large.jpg")
        val target = File(context.cacheDir, "small.jpg")
        try {
            val bitmap =
                android.graphics.Bitmap.createBitmap(
                    4000,
                    3000,
                    android.graphics.Bitmap.Config.RGB_565,
                )
            source.outputStream().use {
                bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it)
            }
            bitmap.recycle()
            val meta = inspect(source, false)
            assertTrue(meta.preview!!.width <= 768)
            compressFile(source.path, target.path, 80u, 640u)
            val result = inspect(target, false)
            assertEquals(640, result.width)
            assertEquals(480, result.height)
        } finally {
            source.delete()
            target.delete()
        }
    }

    @Test fun transcodesVideoAndRemovesAudio() = transcode(false)

    @Test fun transcodesVideoAndKeepsAudio() = transcode(true)

    private fun transcode(audio: Boolean) {
        val source = fixture("clip.webm")
        val result = File(context.cacheDir, "result.mp4")
        try {
            val media = inspect(source, true)
            runBlocking {
                withTimeout(60_000) {
                    exportVideo(
                        context,
                        media,
                        result,
                        144,
                        suggestedKbps(media.bitrateKbps, audio),
                        audio,
                    ) {}
                }
            }
            Log.i("RustArcade", "audio=$audio video bytes ${source.length()} to ${result.length()}")
            assertEquals(144, inspect(result, true).height)
            // A reserved 400 kB MP4 header would dwarf this one-second fixture.
            assertTrue(result.length() in 1L..150_000L)
            val reader = MediaMetadataRetriever()
            try {
                reader.setDataSource(result.path)
                assertEquals(
                    audio,
                    reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) != null,
                )
            } finally {
                reader.release()
            }
        } finally {
            source.delete()
            result.delete()
        }
    }
}
