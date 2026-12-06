package com.example.mattermost

import android.content.Context
import android.net.Uri
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

internal class DraftStore(context: Context, server: Server, user: Person) {
    private val cipher = RecordCipher("mattermost_drafts")
    private val account = MessageDigest.getInstance("SHA-256")
        .digest("${server.address.url}\u0000${user.id}".toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
    private val preferences = context.getSharedPreferences("drafts_$account", Context.MODE_PRIVATE)
    private val revisions = mutableMapOf<String, Long>()

    fun read(): Map<String, Draft> = preferences.all.mapNotNull { (target, stored) ->
        runCatching { target to decode(JSONObject(cipher.decrypt(stored as String))) }.getOrNull()
    }.toMap()

    @Synchronized
    fun write(target: String, draft: Draft?, revision: Long) {
        if (revision < (revisions[target] ?: 0L)) return
        val edit = preferences.edit()
        if (draft == null || draft.message.isEmpty() && draft.files.isEmpty()) {
            edit.remove(target)
        } else {
            edit.putString(target, cipher.encrypt(encode(draft).toString()))
        }
        check(edit.commit())
        revisions[target] = revision
    }

    private fun encode(draft: Draft): JSONObject = JSONObject()
        .put("message", draft.message)
        .put("id", draft.pendingId)
        .put("inFlight", draft.sending)
        .put("retry", draft.error != null)
        .put("files", JSONArray(draft.files.map { attachment ->
            JSONObject()
                .put("uri", attachment.uri.toString())
                .put("name", attachment.name)
                .put("mime", attachment.mime)
                .put("size", attachment.size)
                .put("uploaded", attachment.uploaded?.let { file ->
                    JSONObject().put("id", file.id).put("name", file.name)
                        .put("mime", file.mime).put("size", file.size).put("preview", file.hasPreview)
                })
        }))

    private fun decode(json: JSONObject): Draft {
        val files = json.optJSONArray("files") ?: JSONArray()
        val attachments = List(files.length()) { index ->
            val file = files.getJSONObject(index)
            val uploaded = file.optJSONObject("uploaded")?.let {
                FileInfo(it.getString("id"), it.getString("name"), it.getString("mime"), it.getLong("size"),
                    it.optBoolean("preview"))
            }
            Attachment(
                Uri.parse(file.getString("uri")),
                file.getString("name"),
                file.getString("mime"),
                file.getLong("size"),
                uploaded,
            )
        }
        val uncertain = json.optBoolean("inFlight") || json.optBoolean("retry")
        return Draft(
            message = json.getString("message"),
            files = attachments,
            pendingId = json.getString("id"),
            error = if (uncertain) "Check the conversation before retrying this draft." else null,
        )
    }
}
