package com.example.mattermost

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EmojiOnlyTest {
    private val known = setOf("tada", "party_parrot")
    private fun only(message: String) = isOnlyEmoji(message) { it in known }

    @Test
    fun acceptsEmojisAlone() {
        assertTrue(only("🎉"))
        assertTrue(only("🎉🎉 🎉"))
        assertTrue(only(" 👍🏽 "))
        assertTrue(only("👨‍👩‍👧"))
        assertTrue(only("🇩🇪"))
        assertTrue(only("❤️"))
        assertTrue(only(":tada:"))
        assertTrue(only(":party_parrot: 🎉"))
    }

    @Test
    fun countsAJoinedEmojiOnce() {
        assertTrue(only("👨‍👩‍👧‍👦".repeat(8)))
        assertFalse(only("👨‍👩‍👧‍👦".repeat(9)))
    }

    @Test
    fun rejectsEverythingElse() {
        assertFalse(only(""))
        assertFalse(only("   "))
        assertFalse(only("hi 🎉"))
        assertFalse(only("🎉!"))
        assertFalse(only(":unknown:"))
        assertFalse(only("1"))
        assertFalse(only("™"))
        assertFalse(only("🇩"))
        assertFalse(only("🎉".repeat(9)))
    }
}
