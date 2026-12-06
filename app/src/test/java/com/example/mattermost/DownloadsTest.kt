package com.example.mattermost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadsTest {
    @Test
    fun keepsOrdinaryNames() = assertEquals("writeup.pdf", Downloads.safeName("writeup.pdf"))

    @Test
    fun dropsFolders() = assertEquals("passwd", Downloads.safeName("../../etc/passwd"))

    @Test
    fun replacesNamesThatArentFiles() {
        assertEquals("file", Downloads.safeName(".."))
        assertEquals("file", Downloads.safeName("dir/"))
        assertEquals("file", Downloads.safeName(".part"))
        assertEquals("ab", Downloads.safeName("a\u0000b"))
    }

    @Test
    fun findsTheFolderOfASharedStorageDocument() {
        assertEquals("primary:Download/ctf", Downloads.folderOfPath("primary:Download/ctf/notes.txt", ':'))
        assertEquals("primary:", Downloads.folderOfPath("primary:notes.txt", ':'))
        assertEquals(null, Downloads.folderOfPath("notes.txt", ':'))
    }

    @Test
    fun recognisesTheDownloadsFolder() {
        assertTrue(Downloads.isDownloadsFolder("downloads"))
        assertTrue(Downloads.isDownloadsFolder("primary:Download"))
        assertTrue(Downloads.isDownloadsFolder("raw:/storage/emulated/0/Download"))
        assertFalse(Downloads.isDownloadsFolder("primary:Download/CTF"))
        assertFalse(Downloads.isDownloadsFolder("primary:Documents"))
        assertFalse(Downloads.isDownloadsFolder("raw:/storage/emulated/0/Download/CTF"))
        assertFalse(Downloads.isDownloadsFolder("primary:"))
    }
}
