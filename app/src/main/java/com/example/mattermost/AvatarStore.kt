package com.example.mattermost

import android.content.Context
import java.io.File
import java.security.MessageDigest

/**
 * Profile pictures kept on the device, so that they show at once when the app opens instead of after they download.
 * Each is a file named for the user and the picture's version; a new picture replaces the old one. The system may
 * clear them whenever it needs the space, which only means they download again.
 */
internal class AvatarStore(context: Context, server: Server, user: Person) {
    private val directory = File(
        File(context.cacheDir, "avatars"),
        MessageDigest.getInstance("SHA-256")
            .digest("${server.address.url}\u0000${user.id}".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) },
    )

    private fun file(userId: String, version: Long) = File(directory, "$userId.$version")

    /** The version of each person's stored picture, by user id. */
    fun versions(): Map<String, Long> = directory.listFiles().orEmpty().mapNotNull { file ->
        val version = file.name.substringAfterLast('.', "").toLongOrNull() ?: return@mapNotNull null
        file.name.substringBeforeLast('.') to version
    }.toMap()

    fun read(userId: String, version: Long): ByteArray? = runCatching { file(userId, version).readBytes() }.getOrNull()

    @Synchronized
    fun write(userId: String, version: Long, data: ByteArray) {
        directory.mkdirs()
        val target = file(userId, version)
        val partial = File(directory, "${target.name}.part")
        partial.writeBytes(data)
        if (!partial.renameTo(target)) partial.delete()
        directory.listFiles().orEmpty().forEach {
            if (it.name.startsWith("$userId.") && it != target) it.delete()
        }
        val all = directory.listFiles().orEmpty()
        if (all.size > LIMIT) all.sortedBy { it.lastModified() }.take(all.size - LIMIT).forEach { it.delete() }
    }

    @Synchronized
    fun clear() {
        directory.deleteRecursively()
    }

    private companion object {
        const val LIMIT = 600
    }
}
