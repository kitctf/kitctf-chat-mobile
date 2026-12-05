package com.example.mattermost

import org.junit.Assert.assertEquals
import org.junit.Test

class GalleryTest {
    @Test
    fun tilesUpToSixPicturesInRowsOfUpToThree() {
        assertEquals(
            listOf(emptyList(), listOf(1), listOf(2), listOf(1, 2), listOf(2, 2), listOf(2, 3), listOf(3, 3)),
            (0..6).map(::galleryRows),
        )
    }

    @Test
    fun moreThanSixShowSixTiles() {
        assertEquals(listOf(3, 3), galleryRows(10))
    }
}
