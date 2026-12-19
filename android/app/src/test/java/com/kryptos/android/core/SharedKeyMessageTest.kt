package com.kryptos.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedKeyMessageTest {
    @Test fun sharedKeyMessagesNeedNoContactAndUseRandomSalt() {
        val secret = "a long independently shared secret"
        val message = "Meet at 10:00 👋\nПривет"
        val first = KryptosCore.encrypt(message, secret)
        val second = KryptosCore.encrypt(message, secret)
        assertNotEquals(first, second)
        assertTrue(KryptosCore.containsMessage(first))
        assertEquals(message, KryptosCore.decrypt(first, secret))
        assertEquals(message, KryptosCore.decrypt(second, secret))
    }

    @Test(expected = CipherException::class)
    fun wrongSharedKeyCannotDecrypt() {
        val sealed = KryptosCore.encrypt("private message", "correct shared secret")
        KryptosCore.decrypt(sealed, "different shared secret")
    }

    @Test(expected = CipherException::class)
    fun modifiedSharedKeyMessageFailsAuthentication() {
        val secret = "shared authentication test secret"
        val sealed = KryptosCore.encrypt("private message", secret)
        val bytes = requireNotNull(WireFormat.tokenBytes(sealed))
        bytes[bytes.lastIndex] = (bytes.last().toInt() xor 1).toByte()
        KryptosCore.decrypt(WireFormat.token(bytes), secret)
    }

    @Test fun sharedKeysUseCanonicalUnicodeWithoutTrimming() {
        val sealed = KryptosCore.encrypt("message", " café shared key ")
        assertEquals("message", KryptosCore.decrypt(sealed, " cafe\u0301 shared key "))
    }
}
