package com.example.mattermost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmojiTableTest {
    private val tones = listOf("1F3FB" to "light", "1F3FC" to "medium_light", "1F3FD" to "medium", "1F3FE" to "medium_dark", "1F3FF" to "dark")

    private fun glyph(points: String) = points.split('-').joinToString("") { String(Character.toChars(it.toInt(16))) }

    /** Like the table's file: variants without a category, and again with one, as it also has them. */
    private val table = EmojiTable(
        listOf(SystemEmoji(listOf("+1", "thumbsup"), glyph("1F44D"), "people-body")) +
            tones.map { (point, name) -> SystemEmoji(listOf("+1_${name}_skin_tone", "thumbsup_${name}_skin_tone"), glyph("1F44D-$point"), "") } +
            // Written with the variation selector, which its variants leave out.
            SystemEmoji(listOf("point_up"), glyph("261D-FE0F"), "people-body") +
            tones.map { (point, name) -> SystemEmoji(listOf("point_up_${name}_skin_tone"), glyph("261D-$point"), "") } +
            SystemEmoji(listOf("smile"), glyph("1F604"), "smileys-emotion") +
            tones.map { (point, name) -> SystemEmoji(listOf("+1_${name}_skin_tone"), glyph("1F44D-$point"), "people-body") } +
            SystemEmoji(listOf("couple_light_skin_tone_dark_skin_tone"), glyph("1F469-1F3FB-200D-1F91D-200D-1F468-1F3FF"), "people-body"),
    )

    @Test
    fun theGridListsEachEmojiOnceAndWithoutItsVariants() {
        assertEquals(listOf("+1", "point_up", "smile"), table.pickable.map { it.name })
    }

    @Test
    fun anEmojiComesWithItsFiveTonesInOrder() {
        val thumbs = table.toneVariants(table.pickable.first())!!
        assertEquals(listOf("+1", "+1_light_skin_tone", "+1_medium_light_skin_tone", "+1_medium_skin_tone",
            "+1_medium_dark_skin_tone", "+1_dark_skin_tone"), thumbs.map { it.name })
        // Even where the emoji spells out a variation selector that its variants don't.
        assertEquals(6, table.toneVariants(table.pickable[1])!!.size)
        assertNull(table.toneVariants(table.pickable[2]))
    }

    @Test
    fun searchFindsEachVariantOnceWhateverTheNumberOfEntries() {
        assertEquals(1 + 5 + 1 + 5 + 1 + 1, table.searchable.size)
        assertTrue(table.searchable.any { it.name == "+1_dark_skin_tone" })
    }

    @Test
    fun namesComeInTheChosenTone() {
        val none = Emojis(table)
        val dark = Emojis(table, tone = 5)
        assertEquals("thumbsup", none.toned("thumbsup"))
        assertEquals("thumbsup_dark_skin_tone", dark.toned("thumbsup"))
        assertEquals("point_up_dark_skin_tone", dark.toned("point_up"))
        // Not for what has no tones, or is in one already.
        assertEquals("smile", dark.toned("smile"))
        assertEquals("thumbsup_light_skin_tone", dark.toned("thumbsup_light_skin_tone"))
        assertFalse(dark.toned("nothing") != "nothing")
    }

    @Test
    fun suggestionsOfferTheEmojiInTheChosenToneAndVariantsOnlyWhenAskedFor() {
        val dark = Emojis(table, tone = 5)
        assertEquals(listOf("thumbsup_dark_skin_tone"), emojiSuggestions("thumbsup", emptyList(), dark))
        assertEquals(listOf("thumbsup_light_skin_tone"), emojiSuggestions("thumbsup_light", emptyList(), dark))
    }
}
