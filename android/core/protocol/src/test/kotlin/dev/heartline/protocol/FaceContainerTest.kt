package dev.heartline.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class FaceContainerTest {
    private fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    // watchfaces/gt2face.py pack() of: {3: {1: {1: 2, 2: {1: 2, 2: 1}}, 2: 1}, 5: {3: [a progress ring field on heart
    // rate, a steps field with x -3]}} and two small images (1x1 and 2x1)
    private val python = hex(
        "554948480200ffffffffff014ada00003b0040f7000018720d00ffffffffffffd3000000ffffffffffffffffffffffffffffffffffff" +
            "ffffffffffffffffffffffffffffffffffffffffff014000000012000000300000000a04084c10031a040800100c2a04080c10400a08" +
            "080212040802100110011a2408041a200a14084f10e3011d00005c43250000fa432d66665a4220cfbdd6ff0f280930001a1808022a14" +
            "10011a100a0e08fdffffffffffffffff0110d701010000001d000000ff424dffff010000000100000020000000180000000100000003" +
            "0201ff424dffff02000000010000002000000018000000010000000708090603040502",
    )

    @Test fun unpackingAndPackingGivesTheSameBytes() {
        val face = FaceContainer.unpack(python)
        assertEquals(2, face.images.size)
        assertEquals(setOf(3, 5), face.params.keys)
        val fields = face.params[5]!!.all(3)
        assertEquals(2, fields.size)
        val ring = (fields[0] as FaceParams).child(3)!!
        assertEquals(220f, ring.child(1)!![3])
        assertEquals(0xFFF59ECFL, ring[4])
        assertEquals(-3L, ((fields[1] as FaceParams).child(5)!!.child(3)!!.child(1)!![1]))
        assertArrayEquals(python, face.pack())
    }

    @Test fun buildingTheSameFaceGivesTheSameBytes() {
        val params = java.util.TreeMap<Int, FaceParams>()
        params[3] = FaceParams.of(1 to FaceParams.of(1 to 2, 2 to FaceParams.of(1 to 2, 2 to 1)), 2 to 1)
        val ring = FaceParams.of(1 to FaceParams.of(1 to 79, 2 to 227, 3 to 220f, 4 to 500f, 5 to 54.6f), 4 to 0xFFF59ECFL, 5 to 9, 6 to 0)
        params[5] = FaceParams.of(3 to FaceParams.of(1 to 4, 3 to ring))
            .add(3, FaceParams.of(1 to 2, 5 to FaceParams.of(2 to 1, 3 to FaceParams.of(1 to FaceParams.of(1 to -3, 2 to 215)))))
        val face = FaceContainer(python.copyOf(FaceContainer.HEADER_SIZE), params, mutableListOf())
        face.addImage(FaceContainer.image(intArrayOf(0xFF010203.toInt()), 1, 1))
        face.addImage(FaceContainer.image(intArrayOf(0x06090807, 0x02050403), 2, 1))
        assertArrayEquals(python, face.pack())
    }
}
