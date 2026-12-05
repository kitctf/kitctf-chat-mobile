package com.example.mattermost

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

internal class SessionStore(context: Context, private val localHttp: Boolean) {
    private val cipher = RecordCipher("mattermost_session")
    private val preferences = context.getSharedPreferences("mattermost_session", Context.MODE_PRIVATE)

    fun load(): Session? {
        val payload = preferences.getString("session", null) ?: return null
        return try {
            val json = JSONObject(cipher.decrypt(payload))
            val server = Server(
                ServerAddress.parse(json.getString("url"), localHttp),
                json.getString("name"),
                json.optBoolean("attachments", true),
                json.optLong("maxFileSize", 50L * 1024 * 1024),
            )
            Session(server, json.getString("token"))
        } catch (_: Exception) {
            clear()
            null
        }
    }

    fun save(session: Session) {
        val json = JSONObject()
            .put("url", session.server.address.url)
            .put("name", session.server.name)
            .put("attachments", session.server.attachments)
            .put("maxFileSize", session.server.maxFileSize)
            .put("token", session.token)
        val payload = cipher.encrypt(json.toString())
        check(preferences.edit().putString("session", payload).commit())
    }

    fun clear() {
        check(preferences.edit().remove("session").commit())
    }

}

internal class RecordCipher(private val alias: String) {
    fun decrypt(payload: String): String {
        val (iv, encrypted) = payload.split(".").map { Base64.decode(it, Base64.NO_WRAP) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(encrypted), Charsets.UTF_8)
    }

    fun encrypt(value: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        return listOf(cipher.iv, cipher.doFinal(value.toByteArray(Charsets.UTF_8)))
            .joinToString(".") { Base64.encodeToString(it, Base64.NO_WRAP) }
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(
                    alias,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build(),
            )
            generateKey()
        }
    }
}
