package dev.heartline.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class WatchFaceTest {
    private fun hex(s: String) = s.replace(" ", "").chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    // The first 32 bytes of a real GTR 2e face (twinko/xdrip-watchface-collection), padded to a 1000-byte file.
    private val face = hex("55494848 0200ffff ffffff01 4ada0000 3b00 40f70000 18720d00 ffffffffffff") + ByteArray(1000 - 32)

    @Test fun readsTheHeader() {
        assertNull(WatchFaceFile.problem(face))
        assertEquals(59, WatchFaceFile.deviceId(face))
        assertEquals(0xF740L, WatchFaceFile.faceId(face))
    }

    @Test fun sizeCommandIsSizeThenId() {
        // 1000 = e8 03 00 00, then bytes 18-21 as they are in the file
        assertArrayEquals(hex("3900 e8030000 40f70000"), WatchFaceFile.sizeCommand(face))
    }

    @Test fun refusesOtherFiles() {
        assertNotNull(WatchFaceFile.problem(ByteArray(100)))
        val agps = face.copyOf().also { it[4] = 4 }  // an A-GPS bundle is UIHH too, with 04 here
        assertNotNull(WatchFaceFile.problem(agps))
        assertNotNull(WatchFaceFile.problem(face.copyOf(60)))
    }
}
