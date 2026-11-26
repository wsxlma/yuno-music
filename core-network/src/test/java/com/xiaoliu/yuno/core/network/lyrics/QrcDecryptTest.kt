package com.xiaoliu.yuno.core.network.lyrics

import org.junit.Assert.assertEquals
import org.junit.Test

class QrcDecryptTest {
    @Test
    fun firstBlockMatchesUpstream() {
        val encrypted = "E5D94A70C91F7022".chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val plain = QrcDecrypt.decryptBlockForTest(encrypted)
        assertEquals("789c4d9a5baf56d7", plain.joinToString("") { "%02x".format(it) })
    }
}
