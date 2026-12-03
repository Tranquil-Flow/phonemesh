package org.phonemesh.core.group

import java.nio.ByteBuffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class GroupReaderRetentionTest {
    @Test fun aLegacyGapKeepsOnlyItsOneUseMaterialOnResave() {
        val marker = ByteArray(32) { (it + 1).toByte() }
        val code = ByteArray(8) { 0x55 }
        // Historical reader encoding, with one missed position. All bytes are synthetic.
        val legacy = ByteBuffer.allocate(33 + 33 + 32 + 4 + 1 + 4 + 32 + 12 + 8 + 32)
            .put(ByteArray(98)).putInt(2).put(1).putInt(0)
            .put(ByteArray(32)).put(ByteArray(12)).put(code).put(marker).array()
        val group = ByteArray(16)
        val saved = GroupReader.decode(group, 1, ByteBuffer.wrap(legacy)).encode()
        assertFalse("successor material retired on read", saved.toList().windowed(marker.size).contains(marker.toList()))
        val restored = GroupReader.decode(group, 1, ByteBuffer.wrap(saved))
        assertEquals(listOf(0L), restored.missed())
        assertArrayEquals(code, restored.expectedCodes().first())
    }
}
