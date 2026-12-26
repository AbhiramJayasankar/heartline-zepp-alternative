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

    @Test fun readsTheCurrentFace() {
        assertEquals(61011L, WatchFaceFile.parseCurrent(hex("10fe0001 01 53ee0000")))
        assertEquals(61011L, WatchFaceFile.parseCurrent(hex("10fe0001 01 53ee")))
        assertEquals(null, WatchFaceFile.parseCurrent(hex("10fe0005")))      // not answered
        assertEquals(null, WatchFaceFile.parseCurrent(hex("10fe0001 02 53ee")))  // the read failed
    }

    @Test fun refusesOtherFiles() {
        assertNotNull(WatchFaceFile.problem(ByteArray(100)))
        val agps = face.copyOf().also { it[4] = 4 }  // an A-GPS bundle is UIHH too, with 04 here
        assertNotNull(WatchFaceFile.problem(agps))
        assertNotNull(WatchFaceFile.problem(face.copyOf(60)))
    }

    @Test fun faceListFromTheEventLog() {
        // The app's own log on 2026-12-09: four faces installed, then a fifth id refused
        val log = listOf(
            "Installed a watch face, id 61001 (343 KB)", "Installed a watch face, id 61011 (670 KB)",
            "Installed a watch face, id 61012 (750 KB)", "Installed a watch face, id 61001 (641 KB)",
            "Installed a watch face, id 61021 (307 KB)",
            "Watch face probe-61099 not sent: The watch refused the watch face (103903)",
            "Installed a watch face, id 61011 (787 KB)",
        )
        val list = WatchFaceList.fromEvents(log)
        assertEquals(listOf(61001L, 61011L, 61012L, 61021L), list.ids)
        assertEquals(4, list.limit)
        assert(list.full)
        assert(list.allows(61011))     // replacing one that is there
        assert(!list.allows(61002))    // a new one with no room
        assert(list.removed(61021).allows(61002))
        assert(list.unsure().allows(61002) && list.added(61002).allows(61002))
    }

    @Test fun faceListKeepsAndReads() {
        val list = WatchFaceList(listOf(61001L, 61011L), null).added(61012).added(61011)
        assertEquals(listOf(61001L, 61011L, 61012L), list.ids)
        assertEquals(list, WatchFaceList.decode(list.encode()))
        assertEquals(WatchFaceList(listOf(61001L, 61012L), 2), list.refused(61011))
        assertEquals(WatchFaceList(emptyList(), 3), WatchFaceList.decode("3;"))
        assertNull(WatchFaceList.decode(null))
        assert(WatchFaceList.isFullAnswer(hex("103903")))
        assert(!WatchFaceList.isFullAnswer(hex("103901")))
    }
}
