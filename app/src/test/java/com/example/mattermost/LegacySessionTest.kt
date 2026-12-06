package com.example.mattermost

import java.io.ByteArrayOutputStream
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.IvParameterSpec
import org.junit.Assert.assertEquals
import org.junit.Test

class LegacySessionTest {
    private fun varint(out: ByteArrayOutputStream, value: Int) {
        var v = value
        while (v >= 0x80) {
            out.write(v and 0x7f or 0x80)
            v = v shr 7
        }
        out.write(v)
    }

    private fun field(number: Int, data: ByteArray): ByteArray = ByteArrayOutputStream().apply {
        varint(this, number shl 3 or 2)
        varint(this, data.size)
        write(data)
    }.toByteArray()

    /** What DataStore writes for string preferences, plus one value of another type, which is skipped. */
    private fun preferences(values: Map<String, String>): ByteArray = ByteArrayOutputStream().apply {
        for ((key, value) in values) {
            write(field(1, field(1, key.toByteArray()) + field(2, field(5, value.toByteArray()))))
        }
        // An integer preference: key "n", value field 3 as a varint.
        write(field(1, field(1, "n".toByteArray()) + field(2, byteArrayOf(0x18, 0x05))))
    }.toByteArray()

    @Test
    fun readsTheStringsOfADataStoreFile() {
        val long = "x".repeat(300)
        assertEquals(
            mapOf("https://chat.kitctf.de:c" to "KeystoreAESGCM_NoAuth", "https://chat.kitctf.de:p" to long),
            LegacySession.parsePreferences(preferences(mapOf("https://chat.kitctf.de:c" to "KeystoreAESGCM_NoAuth", "https://chat.kitctf.de:p" to long))),
        )
    }

    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    @Test
    fun decryptsWhatTheOldAppEncryptedWithGcm() {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
        val bytes = cipher.iv + cipher.doFinal("token-123".toByteArray())
        assertEquals(12, cipher.iv.size)
        assertEquals("token-123", LegacySession.decrypt(key, "KeystoreAESGCM_NoAuth", bytes))
    }

    @Test
    fun decryptsWhatTheOldAppEncryptedWithCbc() {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding").apply { init(Cipher.ENCRYPT_MODE, key) }
        val bytes = cipher.iv + cipher.doFinal("token-456".toByteArray())
        assertEquals("token-456", LegacySession.decrypt(key, "KeystoreAESCBC", bytes))
    }

    @Test
    fun decodesBase64WithLineBreaks() {
        val data = ByteArray(100) { it.toByte() }
        assertEquals(data.toList(), decodeBase64(Base64.getMimeEncoder().encodeToString(data) + "\n").toList())
    }

    @Test
    fun removesTheOldAppsFilesAndKeepsThoseThatBelongToThisOne() {
        assertEquals(true, LegacySession.isLeftover("files", "datastore"))
        assertEquals(true, LegacySession.isLeftover("files", "mmkv"))
        assertEquals(false, LegacySession.isLeftover("files", "shared"))
        assertEquals(false, LegacySession.isLeftover("files", "PersistedInstallation.0123.json"))
        assertEquals(true, LegacySession.isLeftover("databases", "app.db"))
        assertEquals(false, LegacySession.isLeftover("databases", "com.google.android.datatransport.events"))
        assertEquals(true, LegacySession.isLeftover("shared_prefs", "RN_KEYCHAIN.xml"))
        for (own in listOf("mattermost_session.xml", "mattermost_push.xml", "drafts_abc.xml", "saved_files_abc.xml", "workspace_ab.xml", "reversed_categories_ab.xml", "com.google.android.gms.appid.xml")) {
            assertEquals(own, false, LegacySession.isLeftover("shared_prefs", own))
        }
        assertEquals(true, LegacySession.isLeftover("", "app_webview"))
        assertEquals(false, LegacySession.isLeftover("", "cache"))
        assertEquals(false, LegacySession.isLeftover("", "lib"))
    }
}
