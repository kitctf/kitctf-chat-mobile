package com.example.mattermost

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MessageCardTest {
    private fun field(name: String, short: Boolean) = CardField(name, "value", short)

    @Test
    fun shortFieldsGoTwoToARowAndOthersGoAlone() {
        val rows = cardRows(listOf(
            field("a", true), field("b", true), field("c", true), field("d", false), field("e", true),
        ))
        assertEquals(listOf(listOf("a", "b"), listOf("c"), listOf("d"), listOf("e")), rows.map { row -> row.map { it.title } })
    }

    @Test
    fun aLongFieldNeverJoinsAShortOne() {
        val rows = cardRows(listOf(field("a", false), field("b", true)))
        assertEquals(listOf(listOf("a"), listOf("b")), rows.map { row -> row.map { it.title } })
    }

    @Test
    fun namedColoursAndHexColoursAreKnownAndOthersAreNot() {
        assertEquals(Color(0xFFD24B4E), cardColor("danger"))
        assertEquals(Color(0xFF2FA44F), cardColor("#2FA44F"))
        assertNull(cardColor(""))
        assertNull(cardColor("#nothex"))
        assertNull(cardColor("teal"))
    }
}
