package com.example.mattermost

import org.junit.Assert.assertEquals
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
}
