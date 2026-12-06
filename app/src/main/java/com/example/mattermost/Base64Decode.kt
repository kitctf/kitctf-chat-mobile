package com.example.mattermost

/** Decodes Base64 of either alphabet, padded or not, ignoring line breaks. Unlike Android's, this runs in unit tests. */
internal fun decodeBase64(text: String): ByteArray {
    val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    val out = java.io.ByteArrayOutputStream()
    var bits = 0
    var count = 0
    for (c in text.filterNot { it.isWhitespace() }.trimEnd('=')) {
        val value = alphabet.indexOf(if (c == '-') '+' else if (c == '_') '/' else c)
        require(value >= 0)
        bits = bits shl 6 or value
        count += 6
        if (count >= 8) {
            count -= 8
            out.write(bits shr count and 0xff)
        }
    }
    return out.toByteArray()
}
