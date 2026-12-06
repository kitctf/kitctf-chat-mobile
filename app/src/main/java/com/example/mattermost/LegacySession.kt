package com.example.mattermost

import android.content.Context
import java.io.File
import java.security.Key
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec

/**
 * The session of the app that this one replaces, so that people don't have to sign in again. When Android installs
 * this app over the official Mattermost app that KITCTF Chat was built from, it keeps that app's files and keys. The
 * app stores each server's session token with react-native-keychain: encrypted with an AES key in the Android
 * Keystore named after the server's URL, and written to a DataStore file (or, before version 10 of the library, to
 * shared preferences) as `<url>:c` (the cipher), `<url>:u` (the user name, which is the token too) and `<url>:p` (the
 * password, the token).
 */
internal object LegacySession {
    data class Found(val serverUrl: String, val token: String, val service: String)

    private const val STORE = "RN_KEYCHAIN"
    private const val AES_CBC = "KeystoreAESCBC"
    private const val AES_GCM = "KeystoreAESGCM"
    private const val AES_GCM_NO_AUTH = "KeystoreAESGCM_NoAuth"

    /** The names that this app's own preferences files begin with. */
    private val OWN_PREFERENCES = listOf("mattermost_", "drafts_", "saved_files_", "workspace_", "reversed_categories_")

    /** Whether the old app's session has been taken over, or found to be gone, so that it isn't tried again. */
    fun settled(context: Context): Boolean =
        context.getSharedPreferences("mattermost_migration", Context.MODE_PRIVATE).getBoolean("legacy_settled", false)

    fun settle(context: Context) {
        context.getSharedPreferences("mattermost_migration", Context.MODE_PRIVATE).edit().putBoolean("legacy_settled", true).apply()
    }

    /**
     * Takes the old app's leftovers away once its session is dealt with, as the new app has no use for them and the
     * session's token should not stay behind in a second place: its databases, files and preferences, and the
     * Keystore keys of [sessions]. What belongs to this app, to Firebase and to Google Play services stays.
     */
    fun clean(context: Context, sessions: List<Found>) {
        val keystore = runCatching { KeyStore.getInstance("AndroidKeyStore").apply { load(null) } }.getOrNull()
        for (session in sessions) runCatching { keystore?.deleteEntry(session.service) }
        val data = File(context.applicationInfo.dataDir)
        for (directory in listOf("databases", "files", "shared_prefs")) {
            File(data, directory).listFiles()?.filter { isLeftover(directory, it.name) }?.forEach { it.deleteRecursively() }
        }
        data.listFiles()?.filter { isLeftover("", it.name) }?.forEach { it.deleteRecursively() }
    }

    /** Whether the entry [name] in [directory] of the app's data (empty for the top level) is one of the old app's. */
    fun isLeftover(directory: String, name: String): Boolean = when (directory) {
        // The app's own files and what Firebase and Google Play services keep to identify the app.
        "files" -> name != "shared" && !name.startsWith("PersistedInstallation") && !name.startsWith("generatefid")
        "databases" -> !name.startsWith("com.google")
        "shared_prefs" -> OWN_PREFERENCES.none { name.startsWith(it) } && !name.startsWith("com.google") &&
            !name.startsWith("FirebaseHeartBeat") && !name.startsWith("frc_")
        "" -> name.startsWith("app_")
        else -> false
    }

    /** The sessions that the old app left, those on [preferred] first. Empty if there are none. */
    fun read(context: Context, localHttp: Boolean, preferred: String): List<Found> {
        val entries = values(context)
        val keystore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return entries.keys.filter { it.endsWith(":c") }.map { it.removeSuffix(":c") }.mapNotNull { service ->
            val address = runCatching { ServerAddress.parse(service, localHttp) }.getOrNull() ?: return@mapNotNull null
            val key = keystore.getKey(service, null) ?: return@mapNotNull null
            val token = runCatching {
                decrypt(key, entries.getValue("$service:c"), decodeBase64(entries["$service:p"] ?: return@mapNotNull null))
            }.getOrNull()?.takeIf { it.isNotBlank() && it != "undefined" } ?: return@mapNotNull null
            Found(address.url, token, service)
        }.sortedByDescending { it.serverUrl == preferred }
    }

    /** Everything the old app stored, from its DataStore file or else its shared preferences. */
    private fun values(context: Context): Map<String, String> {
        val dataStore = File(context.filesDir, "datastore/$STORE.preferences_pb")
        if (dataStore.isFile) return parsePreferences(dataStore.readBytes())
        val shared = File(context.applicationInfo.dataDir, "shared_prefs/$STORE.xml")
        if (!shared.isFile) return emptyMap()
        return context.getSharedPreferences(STORE, Context.MODE_PRIVATE).all
            .mapNotNull { (key, value) -> (value as? String)?.let { key to it } }.toMap()
    }

    /** The text that [cipher] encrypted into [bytes], which start with the initialization vector. */
    fun decrypt(key: Key, cipher: String, bytes: ByteArray): String {
        val plain = when (cipher) {
            AES_GCM, AES_GCM_NO_AUTH -> Cipher.getInstance("AES/GCM/NoPadding").run {
                init(Cipher.DECRYPT_MODE, key as SecretKey, GCMParameterSpec(128, bytes, 0, 12))
                doFinal(bytes, 12, bytes.size - 12)
            }
            AES_CBC -> Cipher.getInstance("AES/CBC/PKCS5Padding").run {
                init(Cipher.DECRYPT_MODE, key as SecretKey, IvParameterSpec(bytes, 0, 16))
                doFinal(bytes, 16, bytes.size - 16)
            }
            else -> throw IllegalArgumentException(cipher)
        }
        return String(plain, Charsets.UTF_8)
    }

    /**
     * The string values of a DataStore preferences file. It is a protocol buffer: field 1 holds the entries, each a
     * key (field 1) and a value (field 2) whose string is field 5.
     */
    fun parsePreferences(bytes: ByteArray): Map<String, String> {
        val result = mutableMapOf<String, String>()
        for ((field, entry) in fields(bytes)) {
            if (field != 1L) continue
            var key: String? = null
            var value: String? = null
            for ((entryField, data) in fields(entry)) {
                if (entryField == 1L) key = String(data, Charsets.UTF_8)
                if (entryField == 2L) for ((valueField, text) in fields(data)) {
                    if (valueField == 5L) value = String(text, Charsets.UTF_8)
                }
            }
            if (key != null && value != null) result[key] = value
        }
        return result
    }

    /** The length-delimited fields of a protocol buffer message; others are skipped. */
    private fun fields(message: ByteArray): List<Pair<Long, ByteArray>> {
        val out = mutableListOf<Pair<Long, ByteArray>>()
        var at = 0
        fun varint(): Long {
            var result = 0L
            var shift = 0
            while (true) {
                val byte = message[at++].toInt()
                result = result or ((byte and 0x7f).toLong() shl shift)
                if (byte and 0x80 == 0) return result
                shift += 7
            }
        }
        while (at < message.size) {
            val tag = varint()
            when ((tag and 7).toInt()) {
                0 -> varint()
                1 -> at += 8
                5 -> at += 4
                2 -> {
                    val length = varint().toInt()
                    out += (tag shr 3) to message.copyOfRange(at, at + length)
                    at += length
                }
                else -> throw IllegalArgumentException("Unsupported wire type")
            }
        }
        return out
    }
}
