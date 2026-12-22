package dev.wasmdemo.lab

import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test

class MediaTest {
    @Test
    fun lowBitrateInputGetsSmallerVideoBudget() {
        assertEquals(146, suggestedKbps(350, true))
        assertEquals(210, suggestedKbps(350, false))
        assertEquals(96, suggestedKbps(100, true))
        assertEquals(3000, suggestedKbps(0, true))
        assertEquals(3000, suggestedKbps(12000, true))
    }

    @Test
    fun neverReportsLargerFilesAsSavings() {
        assertEquals("节省 25.0%", savings(100, 75))
        assertEquals("增大 10.0%", savings(100, 110))
        assertEquals("大小未知", savings(0, 3))
    }

    @Test
    fun rejectsUnknownLengthStreamsAtLimit() {
        val sink = ByteArrayOutputStream()
        copyLimited(ByteArray(16).inputStream(), sink, 16)
        assertEquals(16, sink.size())
        for (size in listOf(0, 17)) {
            assertThrows(IllegalArgumentException::class.java) {
                copyLimited(ByteArray(size).inputStream(), sink, 16)
            }
        }
    }
}
